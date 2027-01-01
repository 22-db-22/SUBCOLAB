package com.subcolab.android.model

import kotlinx.serialization.Serializable

@Serializable
enum class WorkflowMode(
    val title: String,
    val subtitle: String,
    val isLocalVideo: Boolean,
    val usesColab: Boolean = true,
) {
    WATCH_NOW(
        title = "Watch Now (Live)",
        subtitle = "Smooth live video stream + adaptive chunked subtitles, auto-opens when ready",
        isLocalVideo = false,
        usesColab = true,
    ),
    DOWNLOAD_AND_TRANSLATE(
        title = "Download + Translate",
        subtitle = "Save full <=720p MP4 + English & original subtitles to Downloads/SUBCOLAB",
        isLocalVideo = false,
        usesColab = true,
    ),
    LOCAL_VIDEO_SUBTITLES(
        title = "Saved Device Video",
        subtitle = "Generate English & original subtitles for a video already saved on phone/Drive",
        isLocalVideo = true,
        usesColab = true,
    ),
    DIRECT_VIDEO_ONLY(
        title = "Video Only (With Audio)",
        subtitle = "Save MP4 with audio directly on phone network without Colab translation",
        isLocalVideo = false,
        usesColab = false,
    ),
    DIRECT_AUDIO_ONLY(
        title = "Audio Only (Music Track)",
        subtitle = "Best lossless/Opus + embedded cover art & tags saved directly on phone network",
        isLocalVideo = false,
        usesColab = false,
    ),
}

data class WhisperLanguage(
    val code: String,
    val name: String,
    val aliases: List<String> = emptyList(),
)

object WhisperLanguages {
    val quickChips: List<WhisperLanguage> = listOf(
        WhisperLanguage("auto", "Auto-Detect", listOf("detect", "automatic")),
        WhisperLanguage("zh", "Chinese (Mandarin)", listOf("mandarin", "cn", "chinese")),
        WhisperLanguage("ko", "Korean", listOf("kr", "hangul")),
        WhisperLanguage("ja", "Japanese", listOf("jp", "nihongo")),
    )

    val all: List<WhisperLanguage> = listOf(
        WhisperLanguage("auto", "Auto-Detect (~99 languages)", listOf("detect", "automatic")),
        WhisperLanguage("af", "Afrikaans"),
        WhisperLanguage("am", "Amharic"),
        WhisperLanguage("ar", "Arabic"),
        WhisperLanguage("as", "Assamese"),
        WhisperLanguage("az", "Azerbaijani"),
        WhisperLanguage("ba", "Bashkir"),
        WhisperLanguage("be", "Belarusian"),
        WhisperLanguage("bg", "Bulgarian"),
        WhisperLanguage("bn", "Bengali", listOf("bangla")),
        WhisperLanguage("bo", "Tibetan"),
        WhisperLanguage("br", "Breton"),
        WhisperLanguage("bs", "Bosnian"),
        WhisperLanguage("yue", "Cantonese"),
        WhisperLanguage("ca", "Catalan"),
        WhisperLanguage("zh", "Chinese", listOf("mandarin", "cn")),
        WhisperLanguage("hr", "Croatian"),
        WhisperLanguage("cs", "Czech"),
        WhisperLanguage("da", "Danish"),
        WhisperLanguage("nl", "Dutch", listOf("flemish")),
        WhisperLanguage("en", "English"),
        WhisperLanguage("et", "Estonian"),
        WhisperLanguage("fo", "Faroese"),
        WhisperLanguage("fi", "Finnish"),
        WhisperLanguage("fr", "French", listOf("francais")),
        WhisperLanguage("gl", "Galician"),
        WhisperLanguage("ka", "Georgian"),
        WhisperLanguage("de", "German", listOf("deutsch")),
        WhisperLanguage("el", "Greek"),
        WhisperLanguage("gu", "Gujarati"),
        WhisperLanguage("ht", "Haitian Creole", listOf("haitian")),
        WhisperLanguage("ha", "Hausa"),
        WhisperLanguage("haw", "Hawaiian"),
        WhisperLanguage("he", "Hebrew", listOf("iw")),
        WhisperLanguage("hi", "Hindi"),
        WhisperLanguage("hu", "Hungarian"),
        WhisperLanguage("is", "Icelandic"),
        WhisperLanguage("id", "Indonesian", listOf("in")),
        WhisperLanguage("it", "Italian", listOf("italiano")),
        WhisperLanguage("ja", "Japanese", listOf("jp", "nihongo")),
        WhisperLanguage("jw", "Javanese"),
        WhisperLanguage("kn", "Kannada"),
        WhisperLanguage("kk", "Kazakh"),
        WhisperLanguage("km", "Khmer"),
        WhisperLanguage("ko", "Korean", listOf("kr", "hangul")),
        WhisperLanguage("lo", "Lao"),
        WhisperLanguage("la", "Latin"),
        WhisperLanguage("lv", "Latvian"),
        WhisperLanguage("ln", "Lingala"),
        WhisperLanguage("lt", "Lithuanian"),
        WhisperLanguage("lb", "Luxembourgish"),
        WhisperLanguage("mk", "Macedonian"),
        WhisperLanguage("mg", "Malagasy"),
        WhisperLanguage("ms", "Malay"),
        WhisperLanguage("ml", "Malayalam"),
        WhisperLanguage("mt", "Maltese"),
        WhisperLanguage("mi", "Maori"),
        WhisperLanguage("mr", "Marathi"),
        WhisperLanguage("mn", "Mongolian"),
        WhisperLanguage("my", "Myanmar (Burmese)", listOf("burmese")),
        WhisperLanguage("ne", "Nepali"),
        WhisperLanguage("no", "Norwegian"),
        WhisperLanguage("nn", "Nynorsk"),
        WhisperLanguage("oc", "Occitan"),
        WhisperLanguage("ps", "Pashto"),
        WhisperLanguage("fa", "Persian", listOf("farsi")),
        WhisperLanguage("pl", "Polish"),
        WhisperLanguage("pt", "Portuguese"),
        WhisperLanguage("pa", "Punjabi", listOf("panjabi")),
        WhisperLanguage("ro", "Romanian"),
        WhisperLanguage("ru", "Russian"),
        WhisperLanguage("sa", "Sanskrit"),
        WhisperLanguage("sr", "Serbian"),
        WhisperLanguage("sn", "Shona"),
        WhisperLanguage("sd", "Sindhi"),
        WhisperLanguage("si", "Sinhala"),
        WhisperLanguage("sk", "Slovak"),
        WhisperLanguage("sl", "Slovenian"),
        WhisperLanguage("so", "Somali"),
        WhisperLanguage("es", "Spanish", listOf("espanol")),
        WhisperLanguage("su", "Sundanese"),
        WhisperLanguage("sw", "Swahili"),
        WhisperLanguage("sv", "Swedish"),
        WhisperLanguage("tl", "Tagalog", listOf("filipino")),
        WhisperLanguage("tg", "Tajik"),
        WhisperLanguage("ta", "Tamil"),
        WhisperLanguage("tt", "Tatar"),
        WhisperLanguage("te", "Telugu"),
        WhisperLanguage("th", "Thai"),
        WhisperLanguage("tr", "Turkish"),
        WhisperLanguage("tk", "Turkmen"),
        WhisperLanguage("uk", "Ukrainian"),
        WhisperLanguage("ur", "Urdu"),
        WhisperLanguage("uz", "Uzbek"),
        WhisperLanguage("vi", "Vietnamese", listOf("viet", "tiengviet")),
        WhisperLanguage("cy", "Welsh"),
        WhisperLanguage("yi", "Yiddish"),
        WhisperLanguage("yo", "Yoruba"),
    )

    fun search(query: String): List<WhisperLanguage> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter { lang ->
            lang.code.lowercase().contains(q) ||
                lang.name.lowercase().contains(q) ||
                lang.aliases.any { it.lowercase().contains(q) }
        }
    }
}

data class SubtitleCue(
    val index: Int = 0,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

@Serializable
data class ChunkRange(
    val startSec: Double,
    val endSec: Double,
)

@Serializable
data class AudioFormatOption(
    val formatId: String,
    val ext: String,
    val acodec: String,
    val abrKbps: Double = 0.0,
    val asrHz: Int = 0,
    val filesizeBytes: Long? = null,
    val isLossless: Boolean = false,
    val isOpus: Boolean = false,
    val note: String = "",
    val label: String = "",
)

@Serializable
enum class AudioQualityPreference(
    val label: String,
    val description: String,
) {
    BEST_OPUS(
        label = "Best Opus (Default)",
        description = "Prioritize highest-quality Opus track, falling back to best available audio",
    ),
    BEST_MP3(
        label = "Best MP3",
        description = "Prioritize MP3 (or encode high-bitrate 320 kbps MP3) with ID3 tags & cover art",
    ),
    BEST_OVERALL(
        label = "Best Overall (Lossless/Opus)",
        description = "Prioritize FLAC/ALAC/WAV lossless if available, else highest-bitrate Opus/M4A",
    ),
}

enum class VideoFormatTier(
    val maxHeight: Int,
    val label: String,
) {
    BEST(maxHeight = 0, label = "Best Video"),
    H1080(maxHeight = 1080, label = "1080p"),
    H720(maxHeight = 720, label = "720p"),
    H360(maxHeight = 360, label = "360p");

    companion object {
        fun fromHeight(maxHeight: Int): VideoFormatTier = when {
            maxHeight <= 0 || maxHeight > 1080 -> BEST
            maxHeight >= 1080 -> H1080
            maxHeight >= 720 -> H720
            else -> H360
        }
    }
}

data class VideoFormatOption(
    val tier: VideoFormatTier,
    val actualHeight: Int,
    val hintText: String? = null,
)

enum class JobPhase {
    IDLE,
    BOOTING_GPU,
    EXTRACTING_STREAM,
    LOADING_MODEL,
    TRANSLATING,
    SAVING_PACK,
    COMPLETED,
    CANCELLED,
    ERROR,
}

object WhisperModels {
    const val DEFAULT_MODEL_ID = "large-v3"
    const val TURBO_MODEL_ID = "large-v3-turbo"

    val allowed: List<Pair<String, String>> = listOf(
        DEFAULT_MODEL_ID to "large-v3 (Best)",
        TURBO_MODEL_ID to "turbo (Fast)",
    )

    fun normalize(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.equals(TURBO_MODEL_ID, ignoreCase = true) ||
            trimmed.equals("turbo", ignoreCase = true) ||
            trimmed.equals(AiModelCatalog.TURBO_ASR_ID, ignoreCase = true)
        ) {
            TURBO_MODEL_ID
        } else {
            DEFAULT_MODEL_ID
        }
    }
}

@Serializable
enum class ModelRole(val label: String) {
    TRANSCRIBE("Transcribe (ASR)"),
    TRANSLATE("Translate (Text)"),
}

@Serializable
enum class ModelAdapterType(val label: String) {
    FASTER_WHISPER("Faster-Whisper (CTranslate2)"),
    WHISPER_JAV("WhisperJAV (Noisy Japanese ASR)"),
    HF_ASR_PIPELINE("HuggingFace ASR Pipeline"),
    GEMINI_AUDIO_DIRECT("Gemini API (Audio Direct)"),
    BUILT_IN_TRANSLATE("Built-in (ASR Native Translate)"),
    LLAMA_CPP_GGUF("llama.cpp GGUF"),
    HF_SEQ2SEQ_MT("HuggingFace Seq2Seq Translation"),
    HF_CAUSAL_MT("HuggingFace CausalLM Translation"),
    GEMINI_TEXT_TRANSLATE("Gemini API (Text Translate)"),
}

@Serializable
data class ColabModelRecipe(
    val id: String,
    val repoId: String,
    val displayName: String,
    val role: ModelRole,
    val adapterType: ModelAdapterType,
    val uncensored: Boolean = true,
    val languagesLabel: String = "Multilingual",
    val isJapaneseOnly: Boolean = false,
    val asrOnlyRequiresTranslator: Boolean = false,
    val preferredTranslatorId: String? = null,
    val speedNote: String = "",
    val vramNote: String = "",
    val version: String = "",
    val versionSource: String? = null,
    val ggufFilename: String? = null,
    val torchDtype: String = "float16",
    val pipPackages: List<String> = emptyList(),
    val promptTemplate: String = "",
    val promptFormatNotes: String = "",
    val sourceLangCodeDefault: String = "jpn_Jpan",
    val targetLangCodeDefault: String = "eng_Latn",
    val isBuiltIn: Boolean = false,
    val isFallbackProtected: Boolean = false,
    val hfNotes: String = "",
)

object AiModelCatalog {
    const val DEFAULT_ASR_ID = "Systran/faster-whisper-large-v3"
    const val TURBO_ASR_ID = "Systran/faster-whisper-large-v3-turbo"
    const val WHISPER_JAV_ID = "meizhong986/WhisperJAV"
    const val WHISPERJAV_GITHUB_REPO = "meizhong986/WhisperJAV"
    const val DEFAULT_WHISPERJAV_VERSION = "1.10.03"
    const val GEMINI_AUDIO_ASR_ID = "gemini-audio-direct"

    const val DEFAULT_TRANSLATE_ID = "built-in"
    const val BUILT_IN_TRANSLATE_ID = DEFAULT_TRANSLATE_ID
    const val GEMINI_TEXT_TRANSLATE_ID = "gemini-text-translate"

    fun whisperJavRecipe(version: String = DEFAULT_WHISPERJAV_VERSION): ColabModelRecipe {
        val cleanVer = version.trim().removePrefix("v").removePrefix("V").ifBlank { DEFAULT_WHISPERJAV_VERSION }
        return ColabModelRecipe(
            id = WHISPER_JAV_ID,
            repoId = WHISPER_JAV_ID,
            displayName = "WhisperJAV (Noisy Japanese / Anti-Hallucination)",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.WHISPER_JAV,
            uncensored = true,
            languagesLabel = "Japanese → English (Noisy Audio / JAV)",
            isJapaneseOnly = true,
            asrOnlyRequiresTranslator = false,
            preferredTranslatorId = null,
            speedNote = "JAV-Tuned + Native EN",
            vramNote = "~3.1 GB VRAM (fp16)",
            version = cleanVer,
            versionSource = "GitHub: $WHISPERJAV_GITHUB_REPO",
            torchDtype = "float16",
            pipPackages = listOf("faster-whisper", "ctranslate2", "hf_transfer"),
            promptFormatNotes = "Noise-robust Japanese ASR + built-in Whisper English translate (single-pass with Built-in).",
            sourceLangCodeDefault = "jpn_Jpan",
            isBuiltIn = true,
        )
    }

    val builtInTranscribeModels: List<ColabModelRecipe> = listOf(
        ColabModelRecipe(
            id = DEFAULT_ASR_ID,
            repoId = DEFAULT_ASR_ID,
            displayName = "Systran Faster-Whisper Large v3",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.FASTER_WHISPER,
            uncensored = true,
            languagesLabel = "Multilingual (99+ langs)",
            speedNote = "Default Accurate",
            vramNote = "~3.1 GB VRAM",
            version = "large-v3",
            isBuiltIn = true,
            isFallbackProtected = true,
        ),
        ColabModelRecipe(
            id = TURBO_ASR_ID,
            repoId = TURBO_ASR_ID,
            displayName = "Systran Faster-Whisper Large v3 Turbo",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.FASTER_WHISPER,
            uncensored = true,
            languagesLabel = "Multilingual (99+ langs)",
            speedNote = "~2–4x Faster",
            vramNote = "~2.2 GB VRAM",
            version = "large-v3-turbo",
            promptFormatNotes = "Fast multilingual ASR; EN translation routes through Whisper large-v3 or Gemini when needed.",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = GEMINI_AUDIO_ASR_ID,
            repoId = GEMINI_AUDIO_ASR_ID,
            displayName = "Gemini API (Audio Direct)",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.GEMINI_AUDIO_DIRECT,
            uncensored = false,
            languagesLabel = "Multilingual (Cloud)",
            speedNote = "Cloud Direct",
            vramNote = "No GPU (CENSORED)",
            version = "Auto-Synced",
            isBuiltIn = true,
        ),
    )

    val builtInTranslateModels: List<ColabModelRecipe> = listOf(
        ColabModelRecipe(
            id = DEFAULT_TRANSLATE_ID,
            repoId = DEFAULT_TRANSLATE_ID,
            displayName = "Built-in (ASR Native Translate)",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.BUILT_IN_TRANSLATE,
            uncensored = true,
            languagesLabel = "Same as ASR Model",
            speedNote = "Single-Pass",
            vramNote = "0 Extra VRAM",
            version = "Native",
            isBuiltIn = true,
            isFallbackProtected = true,
        ),
        ColabModelRecipe(
            id = GEMINI_TEXT_TRANSLATE_ID,
            repoId = GEMINI_TEXT_TRANSLATE_ID,
            displayName = "Gemini API (Flash-Lite / Flash)",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.GEMINI_TEXT_TRANSLATE,
            uncensored = false,
            languagesLabel = "Multilingual (Cloud)",
            speedNote = "Cloud Text Translate",
            vramNote = "No GPU (CENSORED)",
            version = "Auto-Synced",
            isBuiltIn = true,
        ),
    )

    val allBuiltInModels: List<ColabModelRecipe> = builtInTranscribeModels + builtInTranslateModels

    private val protectedIds: Set<String> = setOf(
        DEFAULT_ASR_ID.lowercase(),
        DEFAULT_TRANSLATE_ID.lowercase(),
    )

    private fun allBuiltInTranscribeCatalog(
        includeWhisperJav: Boolean,
        whisperJavVersion: String = DEFAULT_WHISPERJAV_VERSION,
    ): List<ColabModelRecipe> {
        return if (!includeWhisperJav) {
            builtInTranscribeModels
        } else {
            val idx = builtInTranscribeModels.indexOfFirst { it.id == TURBO_ASR_ID }.let { if (it >= 0) it + 1 else builtInTranscribeModels.size }
            buildList {
                addAll(builtInTranscribeModels.take(idx))
                add(whisperJavRecipe(whisperJavVersion))
                addAll(builtInTranscribeModels.drop(idx))
            }
        }
    }

    fun normalizeAsrModelId(
        raw: String?,
        customModels: List<ColabModelRecipe> = emptyList(),
        includeWhisperJav: Boolean = false,
    ): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return DEFAULT_ASR_ID
        if (trimmed.equals(WhisperModels.DEFAULT_MODEL_ID, ignoreCase = true)) return DEFAULT_ASR_ID
        if (trimmed.equals(WhisperModels.TURBO_MODEL_ID, ignoreCase = true) ||
            trimmed.equals("turbo", ignoreCase = true)
        ) {
            return TURBO_ASR_ID
        }
        if (trimmed.equals(WHISPER_JAV_ID, ignoreCase = true)) {
            return if (includeWhisperJav) WHISPER_JAV_ID else DEFAULT_ASR_ID
        }
        val matchBuiltIn = builtInTranscribeModels.firstOrNull {
            it.id.equals(trimmed, ignoreCase = true) || it.repoId.equals(trimmed, ignoreCase = true)
        }
        if (matchBuiltIn != null) return matchBuiltIn.id
        val matchCustom = customModels.firstOrNull {
            it.role == ModelRole.TRANSCRIBE &&
                (includeWhisperJav || !it.id.equals(WHISPER_JAV_ID, ignoreCase = true)) &&
                (it.id.equals(trimmed, ignoreCase = true) || it.repoId.equals(trimmed, ignoreCase = true))
        }
        return matchCustom?.id ?: DEFAULT_ASR_ID
    }

    fun normalizeTranslateModelId(raw: String?, customModels: List<ColabModelRecipe> = emptyList()): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return DEFAULT_TRANSLATE_ID
        val matchBuiltIn = builtInTranslateModels.firstOrNull {
            it.id.equals(trimmed, ignoreCase = true) || it.repoId.equals(trimmed, ignoreCase = true)
        }
        if (matchBuiltIn != null) return matchBuiltIn.id
        val matchCustom = customModels.firstOrNull {
            it.role == ModelRole.TRANSLATE &&
                (it.id.equals(trimmed, ignoreCase = true) || it.repoId.equals(trimmed, ignoreCase = true))
        }
        return matchCustom?.id ?: DEFAULT_TRANSLATE_ID
    }

    fun findRecipe(
        modelId: String?,
        customModels: List<ColabModelRecipe> = emptyList(),
        includeWhisperJav: Boolean = false,
        whisperJavVersion: String = DEFAULT_WHISPERJAV_VERSION,
    ): ColabModelRecipe? {
        val raw = modelId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val mapped = when {
            raw.equals(WhisperModels.DEFAULT_MODEL_ID, ignoreCase = true) -> DEFAULT_ASR_ID
            raw.equals(WhisperModels.TURBO_MODEL_ID, ignoreCase = true) ||
                raw.equals("turbo", ignoreCase = true) -> TURBO_ASR_ID
            else -> raw
        }
        if (mapped.equals(WHISPER_JAV_ID, ignoreCase = true)) {
            return if (includeWhisperJav) whisperJavRecipe(whisperJavVersion) else null
        }
        return (allBuiltInTranscribeCatalog(includeWhisperJav, whisperJavVersion) + builtInTranslateModels)
            .firstOrNull { it.id.equals(mapped, ignoreCase = true) || it.repoId.equals(mapped, ignoreCase = true) }
            ?: customModels.firstOrNull {
                (includeWhisperJav || !it.id.equals(WHISPER_JAV_ID, ignoreCase = true)) &&
                    (it.id.equals(mapped, ignoreCase = true) || it.repoId.equals(mapped, ignoreCase = true))
            }
    }

    fun transcribeModels(
        customModels: List<ColabModelRecipe> = emptyList(),
        includeWhisperJav: Boolean = false,
        whisperJavVersion: String = DEFAULT_WHISPERJAV_VERSION,
    ): List<ColabModelRecipe> {
        val base = allBuiltInTranscribeCatalog(includeWhisperJav, whisperJavVersion)
        val builtInIds = (base.flatMap { listOf(it.id.lowercase(), it.repoId.lowercase()) } +
            WHISPER_JAV_ID.lowercase()).toSet()
        val extra = customModels.filter {
            it.role == ModelRole.TRANSCRIBE &&
                it.id.lowercase() !in builtInIds &&
                it.repoId.lowercase() !in builtInIds
        }
        return base + extra
    }

    fun translateModels(customModels: List<ColabModelRecipe> = emptyList()): List<ColabModelRecipe> {
        val builtInIds = builtInTranslateModels.flatMap { listOf(it.id.lowercase(), it.repoId.lowercase()) }.toSet()
        val extra = customModels.filter {
            it.role == ModelRole.TRANSLATE &&
                it.id.lowercase() !in builtInIds &&
                it.repoId.lowercase() !in builtInIds
        }
        return builtInTranslateModels + extra
    }

    fun hasCustomTranslateModels(customModels: List<ColabModelRecipe> = emptyList()): Boolean {
        val builtInIds = builtInTranslateModels.flatMap { listOf(it.id.lowercase(), it.repoId.lowercase()) }.toSet()
        return customModels.any {
            it.role == ModelRole.TRANSLATE &&
                !it.isBuiltIn &&
                it.id.lowercase() !in builtInIds &&
                it.repoId.lowercase() !in builtInIds
        }
    }

    fun toWorkerFasterWhisperArg(asrModelId: String): String {
        return when (normalizeAsrModelId(asrModelId, includeWhisperJav = true)) {
            TURBO_ASR_ID -> WhisperModels.TURBO_MODEL_ID
            DEFAULT_ASR_ID -> WhisperModels.DEFAULT_MODEL_ID
            else -> asrModelId.trim().ifBlank { WhisperModels.DEFAULT_MODEL_ID }
        }
    }

    fun isFasterWhisperAdapter(asrModelId: String, customModels: List<ColabModelRecipe> = emptyList()): Boolean {
        val recipe = findRecipe(asrModelId, customModels, includeWhisperJav = true)
        return recipe == null || recipe.adapterType == ModelAdapterType.FASTER_WHISPER
    }

    fun isWhisperBeamSearchApplicable(
        asrModelId: String,
        processingEngine: ProcessingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
        customModels: List<ColabModelRecipe> = emptyList(),
    ): Boolean {
        if (processingEngine == ProcessingEngine.GEMINI_ONLY) return false
        val recipe = findRecipe(asrModelId, customModels, includeWhisperJav = true)
        return recipe == null ||
            recipe.adapterType == ModelAdapterType.FASTER_WHISPER ||
            recipe.adapterType == ModelAdapterType.WHISPER_JAV
    }

    fun resolveEffectiveTranslateModelId(
        asrModelId: String,
        requestedTranslateModelId: String,
        customModels: List<ColabModelRecipe> = emptyList(),
    ): String {
        val normAsr = normalizeAsrModelId(asrModelId, customModels, includeWhisperJav = true)
        val normTrans = normalizeTranslateModelId(requestedTranslateModelId, customModels)
        val asrRecipe = findRecipe(normAsr, customModels, includeWhisperJav = true)
        if (asrRecipe?.adapterType == ModelAdapterType.GEMINI_AUDIO_DIRECT) {
            return GEMINI_TEXT_TRANSLATE_ID
        }
        if (asrRecipe?.asrOnlyRequiresTranslator == true && normTrans == BUILT_IN_TRANSLATE_ID) {
            return asrRecipe.preferredTranslatorId ?: GEMINI_TEXT_TRANSLATE_ID
        }
        return normTrans
    }

    fun isGeminiAsr(asrModelId: String, customModels: List<ColabModelRecipe> = emptyList()): Boolean =
        findRecipe(asrModelId, customModels, includeWhisperJav = true)?.adapterType == ModelAdapterType.GEMINI_AUDIO_DIRECT

    fun isGeminiTranslate(translateModelId: String, customModels: List<ColabModelRecipe> = emptyList()): Boolean =
        findRecipe(translateModelId, customModels, includeWhisperJav = true)?.adapterType == ModelAdapterType.GEMINI_TEXT_TRANSLATE

    fun isUncensoredLocalPair(
        asrModelId: String,
        translateModelId: String,
        customModels: List<ColabModelRecipe> = emptyList(),
    ): Boolean {
        val asr = findRecipe(normalizeAsrModelId(asrModelId, customModels, includeWhisperJav = true), customModels, includeWhisperJav = true) ?: return false
        if (asr.adapterType == ModelAdapterType.GEMINI_AUDIO_DIRECT || !asr.uncensored) return false
        val effTransId = resolveEffectiveTranslateModelId(asr.id, translateModelId, customModels)
        val trans = findRecipe(effTransId, customModels, includeWhisperJav = true) ?: return false
        return trans.adapterType != ModelAdapterType.GEMINI_TEXT_TRANSLATE && trans.uncensored
    }

    fun canDeleteCustomModel(modelId: String, customModels: List<ColabModelRecipe>): Boolean {
        val trimmed = modelId.trim().lowercase()
        if (trimmed in protectedIds) return false
        if (trimmed == WHISPER_JAV_ID.lowercase()) return false
        if (allBuiltInModels.any { it.id.equals(trimmed, ignoreCase = true) }) return false
        return customModels.any { it.id.equals(trimmed, ignoreCase = true) && !it.isBuiltIn && !it.isFallbackProtected }
    }

    fun parseHuggingFaceRepoId(rawInput: String): String? {
        var s = rawInput.trim()
        if (s.isEmpty()) return null
        s = s.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        if (s.startsWith("huggingface.co/", ignoreCase = true)) {
            s = s.substringAfter('/')
        } else if (s.startsWith("hf.co/", ignoreCase = true)) {
            s = s.substringAfter('/')
        } else if (s.startsWith("github.com/", ignoreCase = true)) {
            s = s.substringAfter('/')
        }
        s = s.substringBefore('?').substringBefore('#')
        val segments = s.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.size < 2) return null
        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        if (!owner.matches(Regex("[A-Za-z0-9._-]+")) || !repo.matches(Regex("[A-Za-z0-9._-]+"))) {
            return null
        }
        return "$owner/$repo"
    }
}

@Serializable
enum class ProcessingEngine(
    val label: String,
    val description: String,
) {
    AUTO_GEMINI_THEN_COLAB(
        label = "Auto: Gemini -> Colab (Default)",
        description = "Uses your Gemini API key first with instant Colab Whisper fallback on quota/errors",
    ),
    GEMINI_ONLY(
        label = "Gemini API Only",
        description = "Uses Google AI Studio Gemini API exclusively without waking Colab T4",
    ),
    COLAB_ONLY(
        label = "Colab Whisper Only",
        description = "Runs privately on your own Google Colab T4 Whisper runtime",
    ),
}

@Serializable
enum class SubtitleQualityMode(
    val label: String,
    val description: String,
) {
    FAST(
        label = "Fast (Default)",
        description = "Prioritizes Flash-Lite -> Flash -> Normal for speedy low-latency results",
    ),
    QUALITY(
        label = "Quality",
        description = "Prioritizes Normal -> Flash -> Flash-Lite for maximum translation & nuance",
    ),
}

@Serializable
enum class GeminiModelTier(val label: String) {
    FLASH_LITE("Flash-Lite"),
    FLASH("Flash"),
    NORMAL("Pro / Normal"),
}

@Serializable
enum class GeminiCooldownReason {
    RATE_LIMITED,
    PAID_OR_UNAVAILABLE,
}

@Serializable
data class GeminiModelInfo(
    val id: String,
    val displayName: String = "",
    val tier: GeminiModelTier = GeminiModelTier.FLASH,
    val outputTokenLimit: Int = 8192,
    val isPreviewOrExp: Boolean = false,
    val majorVersion: Int = 0,
    val minorVersion: Int = 0,
)

@Serializable
data class GeminiModelCooldown(
    val reason: GeminiCooldownReason,
    val expiresAtMs: Long,
    val detail: String? = null,
)

@Serializable
data class GeminiRegistryCache(
    val models: List<GeminiModelInfo> = emptyList(),
    val lastSyncMs: Long = 0L,
    val cooldowns: Map<String, GeminiModelCooldown> = emptyMap(),
)

@Serializable
data class PodcastResumeState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val completed: Boolean = false,
)

@Serializable
data class AudioMetadataOverride(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val year: String? = null,
)

@Serializable
data class PodcastFolder(
    val id: String,
    val name: String,
    val itemKeys: List<String> = emptyList(),
    val parentFolderId: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
enum class TranscriptFontFamily(val label: String) {
    SANS("Sans"),
    SERIF("Serif"),
    MONO("Mono"),
    SYSTEM("System"),
    ;

    val bundledFontResName: String?
        get() = when (this) {
            SANS -> "transcript_sans"
            SERIF -> "transcript_serif"
            MONO -> "transcript_mono"
            SYSTEM -> null
        }
}

@Serializable
data class ListScrollPosition(
    val firstVisibleItemIndex: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0,
)

@Serializable
data class ColdLaunchUiState(
    val lastTabName: String = MainTab.GENERAL.name,
    val lastAudioSubTabName: String = AudioBrowseMode.RECENT.name,
    val lastVideosFolderId: String? = null,
    val lastPodcastsFolderId: String? = null,
    val scrollPositions: Map<String, ListScrollPosition> = emptyMap(),
    val lastMediaItemKey: String? = null,
    val lastMediaType: String? = null,
    val lastMediaPositionMs: Long = 0L,
    val lastMediaDurationMs: Long = 0L,
    val lastMediaTitle: String? = null,
)

@Serializable
enum class MediaDownloadDestination(val label: String) {
    AUDIO("Music"),
    VIDEO("Videos"),
    PODCASTS("Podcasts"),
    AUDIOBOOKS("Audiobooks"),
}

enum class MoveItemKind {
    AUDIO,
    VIDEO,
    VIDEO_FOLDER,
    PODCAST_FOLDER,
    AUDIOBOOK,
}

enum class MoveDestinationTab(val label: String) {
    AUDIO("Music"),
    VIDEOS("Videos"),
    PODCASTS("Podcasts"),
    AUDIOBOOKS("Audiobooks"),
}

data class MoveDestinationSelection(
    val tab: MoveDestinationTab,
    val folderId: String? = null,
)

object MoveDestinationResolver {
    fun validTabsFor(kind: MoveItemKind): List<MoveDestinationTab> = when (kind) {
        MoveItemKind.AUDIO -> listOf(MoveDestinationTab.AUDIO, MoveDestinationTab.PODCASTS, MoveDestinationTab.AUDIOBOOKS)
        MoveItemKind.AUDIOBOOK -> listOf(MoveDestinationTab.AUDIO, MoveDestinationTab.PODCASTS, MoveDestinationTab.AUDIOBOOKS)
        MoveItemKind.VIDEO -> listOf(MoveDestinationTab.VIDEOS, MoveDestinationTab.PODCASTS)
        MoveItemKind.VIDEO_FOLDER -> listOf(MoveDestinationTab.VIDEOS)
        MoveItemKind.PODCAST_FOLDER -> listOf(MoveDestinationTab.PODCASTS)
    }

    fun validFolderTargets(
        kind: MoveItemKind,
        tab: MoveDestinationTab,
        videoFolders: List<PodcastFolder>,
        podcastFolders: List<PodcastFolder>,
        movingFolderId: String? = null,
    ): List<PodcastFolder> {
        val pool = when (tab) {
            MoveDestinationTab.VIDEOS -> videoFolders
            MoveDestinationTab.PODCASTS -> podcastFolders
            MoveDestinationTab.AUDIO, MoveDestinationTab.AUDIOBOOKS -> return emptyList()
        }
        val filtered = if ((kind == MoveItemKind.VIDEO_FOLDER || kind == MoveItemKind.PODCAST_FOLDER) &&
            !movingFolderId.isNullOrBlank()
        ) {
            pool.filter { candidate ->
                MediaFolderTree.canMoveFolderTo(pool, movingFolderId, candidate.id)
            }
        } else {
            pool
        }
        return filtered.sortedBy { MediaFolderTree.breadcrumbLabel(pool, it.id).lowercase() }
    }

    fun canMoveTo(
        kind: MoveItemKind,
        target: MoveDestinationSelection,
        videoFolders: List<PodcastFolder>,
        podcastFolders: List<PodcastFolder>,
        movingFolderId: String? = null,
    ): Boolean {
        if (target.tab !in validTabsFor(kind)) return false
        val targetFolderId = target.folderId?.takeIf { it.isNotBlank() } ?: return true
        val pool = when (target.tab) {
            MoveDestinationTab.VIDEOS -> videoFolders
            MoveDestinationTab.PODCASTS -> podcastFolders
            MoveDestinationTab.AUDIO, MoveDestinationTab.AUDIOBOOKS -> return false
        }
        if ((kind == MoveItemKind.VIDEO_FOLDER || kind == MoveItemKind.PODCAST_FOLDER) &&
            !movingFolderId.isNullOrBlank()
        ) {
            return MediaFolderTree.canMoveFolderTo(pool, movingFolderId, targetFolderId)
        }
        return pool.any { it.id == targetFolderId }
    }
}

object DownloadDestinationRouter {
    fun validDestinationsForAudio(): List<MediaDownloadDestination> =
        listOf(MediaDownloadDestination.AUDIO, MediaDownloadDestination.PODCASTS, MediaDownloadDestination.AUDIOBOOKS)

    fun validDestinationsForVideo(): List<MediaDownloadDestination> =
        listOf(MediaDownloadDestination.VIDEO, MediaDownloadDestination.PODCASTS)

    fun resolveAudioDestination(raw: MediaDownloadDestination?): MediaDownloadDestination = when (raw) {
        MediaDownloadDestination.PODCASTS -> MediaDownloadDestination.PODCASTS
        MediaDownloadDestination.AUDIOBOOKS -> MediaDownloadDestination.AUDIOBOOKS
        else -> MediaDownloadDestination.AUDIO
    }

    fun resolveVideoDestination(raw: MediaDownloadDestination?): MediaDownloadDestination =
        if (raw == MediaDownloadDestination.PODCASTS) MediaDownloadDestination.PODCASTS else MediaDownloadDestination.VIDEO

    fun resolveValidFolderId(
        destination: MediaDownloadDestination,
        folderId: String?,
        videoFolders: List<PodcastFolder>,
        podcastFolders: List<PodcastFolder>,
    ): String? {
        val clean = folderId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val pool = when (destination) {
            MediaDownloadDestination.VIDEO -> videoFolders
            MediaDownloadDestination.PODCASTS -> podcastFolders
            MediaDownloadDestination.AUDIO, MediaDownloadDestination.AUDIOBOOKS -> return null
        }
        return clean.takeIf { id -> pool.any { it.id == id } }
    }
}

object ColdLaunchStateResolver {
    private val PERSISTABLE_TABS = setOf(
        MainTab.GENERAL,
        MainTab.VIDEOS,
        MainTab.AUDIOBOOKS,
        MainTab.PODCASTS,
        MainTab.AUDIO,
    )

    fun sanitizeTabForPersistence(tab: MainTab, fallback: MainTab = MainTab.GENERAL): MainTab {
        if (tab in PERSISTABLE_TABS) return tab
        return if (fallback in PERSISTABLE_TABS) fallback else MainTab.GENERAL
    }

    fun restoreTopTab(rawTabName: String?): MainTab {
        val clean = rawTabName?.trim()?.uppercase().orEmpty()
        val matched = MainTab.entries.firstOrNull { it.name == clean }
        return if (matched != null && matched in PERSISTABLE_TABS) matched else MainTab.GENERAL
    }

    fun restoreAudioSubTab(rawSubTabName: String?): AudioBrowseMode {
        val clean = rawSubTabName?.trim()?.uppercase().orEmpty()
        return AudioBrowseMode.entries.firstOrNull { it.name == clean } ?: AudioBrowseMode.RECENT
    }

    fun restoreFolderId(folderId: String?, folders: List<PodcastFolder>): String? {
        val clean = folderId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return clean.takeIf { id -> folders.any { it.id == id } }
    }

    fun restoreDestination(state: ColdLaunchUiState): PagerDestination {
        val tab = restoreTopTab(state.lastTabName)
        return when (tab) {
            MainTab.GENERAL -> PagerDestination.General
            MainTab.VIDEOS -> PagerDestination.Videos
            MainTab.AUDIOBOOKS -> PagerDestination.Audiobooks
            MainTab.PODCASTS -> PagerDestination.Podcasts
            MainTab.AUDIO -> PagerDestination.Audio(restoreAudioSubTab(state.lastAudioSubTabName))
            MainTab.CANCELLED_ERROR, MainTab.FFMPEG -> PagerDestination.General
        }
    }

    fun sanitizeForSave(
        raw: ColdLaunchUiState,
        previousTabName: String = MainTab.GENERAL.name,
    ): ColdLaunchUiState {
        val fallbackTab = restoreTopTab(previousTabName)
        val parsedTab = MainTab.entries.firstOrNull { it.name == raw.lastTabName.trim().uppercase() }
        val safeTab = if (parsedTab != null) sanitizeTabForPersistence(parsedTab, fallbackTab) else fallbackTab
        val safeSubTab = restoreAudioSubTab(raw.lastAudioSubTabName)
        val safeScrolls = raw.scrollPositions.entries
            .filter { (k, v) -> k.isNotBlank() && (v.firstVisibleItemIndex >= 0 || v.firstVisibleItemScrollOffset >= 0) }
            .associate { (k, v) ->
                k to ListScrollPosition(
                    firstVisibleItemIndex = v.firstVisibleItemIndex.coerceAtLeast(0),
                    firstVisibleItemScrollOffset = v.firstVisibleItemScrollOffset.coerceAtLeast(0),
                )
            }
        return raw.copy(
            lastTabName = safeTab.name,
            lastAudioSubTabName = safeSubTab.name,
            scrollPositions = safeScrolls,
            lastMediaPositionMs = raw.lastMediaPositionMs.coerceAtLeast(0L),
            lastMediaDurationMs = raw.lastMediaDurationMs.coerceAtLeast(0L),
        )
    }
}

@Serializable
data class LibraryPrefsState(
    val podcastKeys: Set<String> = emptySet(),
    val hiddenAudioKeys: Set<String> = emptySet(),
    val podcastResume: Map<String, PodcastResumeState> = emptyMap(),
    val dismissedBannerIds: Set<String> = emptySet(),
    val metadataOverrides: Map<String, AudioMetadataOverride> = emptyMap(),
    val recentTracks: Map<String, Long> = emptyMap(),
    val removedRecentKeys: Set<String> = emptySet(),
    val podcastPlaybackSpeed: Float = 1.0f,
    val musicPlaybackSpeed: Float = 1.0f,
    val podcastFolders: List<PodcastFolder> = emptyList(),
    val videoFolders: List<PodcastFolder> = emptyList(),
    val transcriptFontFamily: TranscriptFontFamily = TranscriptFontFamily.SANS,
    val transcriptTextSizeSp: Int = TranscriptHelpers.DEFAULT_TEXT_SIZE_SP,
    val coldLaunchState: ColdLaunchUiState = ColdLaunchUiState(),
    val lastAudioDownloadDest: MediaDownloadDestination = MediaDownloadDestination.AUDIO,
    val lastAudioDownloadFolderId: String? = null,
    val lastVideoDownloadDest: MediaDownloadDestination = MediaDownloadDestination.VIDEO,
    val lastVideoDownloadFolderId: String? = null,
    val audiobooks: List<AudiobookEntry> = emptyList(),
    val audiobookSettings: AudiobookSettingsState = AudiobookSettingsState(),
    val audiobookStats: AudiobookStatsState = AudiobookStatsState(),
)

/**
 * Canonical 7-step playback speed list and formatter shared across Player, Transcript dock,
 * and Podcasts speed selector.
 */
object PlaybackSpeedOptions {
    val ALL: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    fun format(speed: Float): String {
        val rounded = (Math.round(speed * 100f) / 100f)
        return when {
            kotlin.math.abs(rounded - 0.5f) < 0.01f -> "0.5x"
            kotlin.math.abs(rounded - 0.75f) < 0.01f -> "0.75x"
            kotlin.math.abs(rounded - 1.0f) < 0.01f -> "1.0x"
            kotlin.math.abs(rounded - 1.25f) < 0.01f -> "1.25x"
            kotlin.math.abs(rounded - 1.5f) < 0.01f -> "1.5x"
            kotlin.math.abs(rounded - 1.75f) < 0.01f -> "1.75x"
            kotlin.math.abs(rounded - 2.0f) < 0.01f -> "2.0x"
            rounded % 1.0f == 0f -> "${rounded.toInt()}.0x"
            else -> "${rounded}x".replace(Regex("0+x$"), "x").replace(".x", ".0x")
        }
    }
}

data class TranscriptParagraph(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Pure JVM-testable helpers for the Podcast Reader-Flow Transcript view:
 * - Source label mapping ("Embedded / Video Subtitles" -> "Embedded Transcript")
 * - Display-only orphan fragment merging (preserves underlying startMs seek target; never mutates disk files)
 * - Clean plain-text `.txt` export (strips SRT indices and `-->` timestamp lines)
 * - Safe filename sanitization (`<sanitized_title>_transcript.txt`)
 * - Text-size clamping (`14sp..22sp`, default `16sp`)
 */
object TranscriptHelpers {
    const val MIN_TEXT_SIZE_SP = 14
    const val MAX_TEXT_SIZE_SP = 22
    const val DEFAULT_TEXT_SIZE_SP = 16

    private val SRT_INDEX_REGEX = Regex("^\\d+$")
    private val TIMESTAMP_ARROW_REGEX = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?[.,]\\d{1,3}\\s*-->\\s*\\d{1,2}:\\d{2}(:\\d{2})?[.,]\\d{1,3}.*$")
    private val INLINE_LRC_TAG_REGEX = Regex("\\[\\d{1,2}:\\d{2}([.:]\\d{1,3})?]")
    private val MULTISPACE_REGEX = Regex("\\s+")
    private val UNSAFE_FILENAME_REGEX = Regex("[^A-Za-z0-9._-]+")
    private val EDGE_PUNCT_REGEX = Regex("^[_.-]+|[_.-]+$")

    fun clampTextSizeSp(sizeSp: Int): Int = sizeSp.coerceIn(MIN_TEXT_SIZE_SP, MAX_TEXT_SIZE_SP)

    fun formatSourceLabel(sourceLabel: String?, isPodcast: Boolean): String? {
        val raw = sourceLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!isPodcast) return raw
        return when {
            raw.equals("Embedded / Video Subtitles", ignoreCase = true) -> "Embedded Transcript"
            raw.equals("Embedded Audio Tag", ignoreCase = true) -> "Embedded Transcript"
            raw.equals("Whisper AI (Cached)", ignoreCase = true) -> "Whisper Transcript"
            raw.equals("Synced Lyrics (Cached)", ignoreCase = true) -> "Synced Transcript"
            raw.equals("Synced .lrc", ignoreCase = true) -> "Synced Transcript"
            raw.equals("Local .txt", ignoreCase = true) -> "Local Transcript"
            raw.equals("Cached .txt", ignoreCase = true) -> "Cached Transcript"
            else -> raw.replace("Lyrics", "Transcript").replace("Subtitles", "Transcript")
        }
    }

    /**
     * Strips stray cue indices, `-->` timestamp arrows, and inline LRC tags from a cue string.
     */
    fun stripCueMetadata(rawText: String): String {
        val kept = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !SRT_INDEX_REGEX.matches(line) &&
                    !TIMESTAMP_ARROW_REGEX.matches(line)
            }
            .map { line -> line.replace(INLINE_LRC_TAG_REGEX, "").trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        return MULTISPACE_REGEX.replace(kept, " ").trim()
    }

    private fun isTerminalPunctuation(text: String): Boolean {
        val last = text.trimEnd('"', '\'', '”', '’', ')', ']', '}').lastOrNull() ?: return false
        return last == '.' || last == '!' || last == '?' || last == '…' || last == '。' || last == '！' || last == '？'
    }

    private fun isShortOrphanFragment(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val words = trimmed.split(MULTISPACE_REGEX).filter { it.isNotBlank() }
        return words.size <= 1 || (words.size <= 2 && trimmed.length <= 16)
    }

    /**
     * Display-only cleanup for Podcast transcript cues:
     * - Strips any leaked cue numbers / `-->` timestamps
     * - Merges tiny 1-word / short orphan fragments onto an adjacent paragraph so reading flows calmly
     * - Always preserves the first cue's underlying `startMs` seek timestamp (and never touches disk files)
     */
    fun buildReaderParagraphs(lines: List<LyricsLine>): List<TranscriptParagraph> {
        if (lines.isEmpty()) return emptyList()

        val cleaned = ArrayList<TranscriptParagraph>(lines.size)
        for (line in lines) {
            val txt = stripCueMetadata(line.text)
            if (txt.isEmpty()) continue
            val start = line.startMs
            val end = maxOf(line.endMs, start)
            cleaned.add(TranscriptParagraph(startMs = start, endMs = end, text = txt))
        }
        if (cleaned.size <= 1) return cleaned

        val merged = ArrayList<TranscriptParagraph>(cleaned.size)
        var i = 0
        while (i < cleaned.size) {
            var cur = cleaned[i]
            // If current cue starts with a tiny orphan fragment and there is a following cue,
            // attach it to the next cue while preserving cur.startMs for tap-to-seek.
            if (merged.isEmpty() && isShortOrphanFragment(cur.text) && i + 1 < cleaned.size) {
                val next = cleaned[i + 1]
                cur = TranscriptParagraph(
                    startMs = if (cur.startMs >= 0L) cur.startMs else next.startMs,
                    endMs = maxOf(cur.endMs, next.endMs),
                    text = "${cur.text} ${next.text}".trim(),
                )
                merged.add(cur)
                i += 2
                continue
            }

            if (isShortOrphanFragment(cur.text) && merged.isNotEmpty()) {
                val prev = merged.removeAt(merged.lastIndex)
                val joinWithSpace = !prev.text.endsWith("-")
                val combined = if (joinWithSpace) "${prev.text} ${cur.text}" else "${prev.text.dropLast(1)}${cur.text}"
                merged.add(
                    TranscriptParagraph(
                        startMs = prev.startMs,
                        endMs = maxOf(prev.endMs, cur.endMs),
                        text = MULTISPACE_REGEX.replace(combined, " ").trim(),
                    ),
                )
            } else if (!isTerminalPunctuation(cur.text) && i + 1 < cleaned.size && isShortOrphanFragment(cleaned[i + 1].text)) {
                val next = cleaned[i + 1]
                val joinWithSpace = !cur.text.endsWith("-")
                val combined = if (joinWithSpace) "${cur.text} ${next.text}" else "${cur.text.dropLast(1)}${next.text}"
                merged.add(
                    TranscriptParagraph(
                        startMs = cur.startMs,
                        endMs = maxOf(cur.endMs, next.endMs),
                        text = MULTISPACE_REGEX.replace(combined, " ").trim(),
                    ),
                )
                i += 2
                continue
            } else {
                merged.add(cur)
            }
            i++
        }
        return merged
    }

    /**
     * Finds the active paragraph index for [positionMs] using underlying startMs/endMs ranges,
     * falling back to the most recent started paragraph if playback sits in a tiny gap between cues.
     */
    fun findActiveParagraphIndex(paragraphs: List<TranscriptParagraph>, positionMs: Long): Int {
        if (paragraphs.isEmpty() || positionMs < 0L) return -1
        val exact = paragraphs.indexOfLast { it.startMs >= 0L && positionMs in it.startMs..it.endMs }
        if (exact >= 0) return exact
        return paragraphs.indexOfLast { it.startMs >= 0L && it.startMs <= positionMs }
    }

    /**
     * Finds the active interleaved cue group index for [positionMs] using exact startMs..endMs
     * matching, falling back to the most recent started group when sitting inside a brief pause.
     */
    fun findActiveGroupIndex(groups: List<LyricsCueGroup>, positionMs: Long): Int {
        if (groups.isEmpty() || positionMs < 0L) return -1
        val exact = groups.indexOfLast { it.startMs >= 0L && positionMs in it.startMs..it.endMs }
        if (exact >= 0) return exact
        return groups.indexOfLast { it.startMs >= 0L && it.startMs <= positionMs }
    }

    /**
     * Computes the target paragraph index directly from a user seek delta (e.g. -10s / +10s dock buttons),
     * clamping the target timestamp to [0L, durationMs] when duration is known.
     */
    fun findSeekTargetParagraphIndex(
        paragraphs: List<TranscriptParagraph>,
        currentPositionMs: Long,
        deltaMs: Long,
        durationMs: Long = 0L,
    ): Int {
        if (paragraphs.isEmpty()) return -1
        val rawTarget = currentPositionMs + deltaMs
        val clamped = if (durationMs > 0L) rawTarget.coerceIn(0L, durationMs) else rawTarget.coerceAtLeast(0L)
        return findActiveParagraphIndex(paragraphs, clamped)
    }

    /**
     * Computes the target interleaved group index directly from a user seek delta.
     */
    fun findSeekTargetGroupIndex(
        groups: List<LyricsCueGroup>,
        currentPositionMs: Long,
        deltaMs: Long,
        durationMs: Long = 0L,
    ): Int {
        if (groups.isEmpty()) return -1
        val rawTarget = currentPositionMs + deltaMs
        val clamped = if (durationMs > 0L) rawTarget.coerceIn(0L, durationMs) else rawTarget.coerceAtLeast(0L)
        return findActiveGroupIndex(groups, clamped)
    }

    /**
     * Builds a clean plain-text `.txt` export without SRT index numbers or `-->` timestamp codes.
     */
    fun buildPlainTextExport(
        lines: List<LyricsLine>,
        interleavedGroups: List<LyricsCueGroup> = emptyList(),
        isPodcast: Boolean = true,
    ): String {
        if (interleavedGroups.isNotEmpty()) {
            return interleavedGroups.mapNotNull { grp ->
                val block = listOfNotNull(grp.originalText, grp.englishText, grp.translitText)
                    .map { stripCueMetadata(it) }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                block.takeIf { it.isNotEmpty() }
            }.joinToString("\n\n").trim()
        }
        return if (isPodcast) {
            buildReaderParagraphs(lines)
                .map { it.text }
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
                .trim()
        } else {
            lines.map { stripCueMetadata(it.text) }
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
                .trim()
        }
    }

    fun sanitizeTranscriptFileName(title: String): String {
        val cleaned = title
            .trim()
            .replace(UNSAFE_FILENAME_REGEX, "_")
            .replace(Regex("_+"), "_")
            .replace(EDGE_PUNCT_REGEX, "")
            .take(80)
            .trimEnd('_', '.', '-')
            .ifBlank { "episode" }
        return "${cleaned}_transcript.txt"
    }
}

/**
 * Pure JVM-testable in-memory search filter for `VideosTab` (works across root and nested folders).
 */
object VideoSearchHelper {
    fun buildFolderNamesByPackId(folders: List<PodcastFolder>): Map<String, String> {
        if (folders.isEmpty()) return emptyMap()
        val map = HashMap<String, MutableList<String>>()
        for (folder in folders) {
            for (key in folder.itemKeys) {
                map.getOrPut(key) { ArrayList(1) }.add(folder.name)
            }
        }
        return map.mapValues { it.value.joinToString(" ") }
    }

    fun matchesPack(
        pack: SavedPack,
        normalizedQuery: String,
        folderNamesByPackId: Map<String, String> = emptyMap(),
    ): Boolean {
        if (normalizedQuery.isEmpty()) return true
        val folderNames = folderNamesByPackId[pack.effectiveId].orEmpty()
        return pack.displayName.contains(normalizedQuery, ignoreCase = true) ||
            pack.titleSlug.contains(normalizedQuery, ignoreCase = true) ||
            pack.effectiveFolder.contains(normalizedQuery, ignoreCase = true) ||
            pack.artist.orEmpty().contains(normalizedQuery, ignoreCase = true) ||
            pack.album.orEmpty().contains(normalizedQuery, ignoreCase = true) ||
            pack.playlistGroupName.orEmpty().contains(normalizedQuery, ignoreCase = true) ||
            pack.sourceLang.contains(normalizedQuery, ignoreCase = true) ||
            pack.detectedLang.orEmpty().contains(normalizedQuery, ignoreCase = true) ||
            folderNames.contains(normalizedQuery, ignoreCase = true)
    }

    fun filterChildFolders(
        allFolders: List<PodcastFolder>,
        childFolders: List<PodcastFolder>,
        allPacksById: Map<String, SavedPack>,
        query: String,
    ): List<PodcastFolder> {
        val q = query.trim()
        if (q.isEmpty()) return childFolders
        val folderNamesByPackId = buildFolderNamesByPackId(allFolders)
        return childFolders.filter { folder ->
            if (folder.name.contains(q, ignoreCase = true)) return@filter true
            val scopeIds = MediaFolderTree.descendantIds(allFolders, folder.id) + folder.id
            allFolders.any { f ->
                f.id in scopeIds && (
                    f.name.contains(q, ignoreCase = true) ||
                        f.itemKeys.any { key ->
                            val pack = allPacksById[key]
                            pack != null && matchesPack(pack, q, folderNamesByPackId)
                        }
                    )
            }
        }
    }

    fun filterPacksInScope(
        allPacks: List<SavedPack>,
        allFolders: List<PodcastFolder>,
        activeFolder: PodcastFolder?,
        query: String,
    ): List<SavedPack> {
        val q = query.trim()
        if (q.isEmpty()) {
            return if (activeFolder != null) {
                val idSet = activeFolder.itemKeys.toSet()
                allPacks.filter { it.effectiveId in idSet }
            } else {
                val allFolderedIds = MediaFolderTree.allReferencedItemKeys(allFolders)
                allPacks.filter { it.effectiveId !in allFolderedIds }
            }
        }
        val folderNamesByPackId = buildFolderNamesByPackId(allFolders)
        return if (activeFolder != null) {
            val scopeIds = MediaFolderTree.descendantIds(allFolders, activeFolder.id) + activeFolder.id
            val candidateKeys = allFolders
                .asSequence()
                .filter { it.id in scopeIds }
                .flatMap { it.itemKeys.asSequence() }
                .toSet()
            allPacks.filter { it.effectiveId in candidateKeys && matchesPack(it, q, folderNamesByPackId) }
        } else {
            allPacks.filter { matchesPack(it, q, folderNamesByPackId) }
        }
    }
}

/**
 * Pure JVM-testable nested virtual folder tree helpers shared by BOTH `Videos` and `Podcasts`.
 * Enforces cycle prevention, safe parent re-parenting on delete, and breadcrumb path resolution.
 */
object MediaFolderTree {
    fun descendantIds(folders: List<PodcastFolder>, folderId: String): Set<String> {
        val childrenByParent = folders.groupBy { it.parentFolderId }
        val result = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(folderId)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (child in childrenByParent[cur].orEmpty()) {
                if (child.id != folderId && result.add(child.id)) {
                    queue.add(child.id)
                }
            }
        }
        return result
    }

    fun canMoveFolderTo(
        folders: List<PodcastFolder>,
        folderId: String,
        targetParentId: String?,
    ): Boolean {
        if (folders.none { it.id == folderId }) return false
        if (targetParentId == null) return true
        if (targetParentId == folderId) return false
        if (folders.none { it.id == targetParentId }) return false
        return targetParentId !in descendantIds(folders, folderId)
    }

    fun moveFolder(
        folders: List<PodcastFolder>,
        folderId: String,
        targetParentId: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): List<PodcastFolder> {
        if (!canMoveFolderTo(folders, folderId, targetParentId)) return folders
        val existing = folders.firstOrNull { it.id == folderId } ?: return folders
        if (existing.parentFolderId == targetParentId) return folders
        return folders.map { folder ->
            if (folder.id == folderId) {
                folder.copy(parentFolderId = targetParentId, updatedAtMs = nowMs)
            } else {
                folder
            }
        }
    }

    /**
     * Removes [folderId] only; re-parents its direct child folders and item keys to
     * `deleted.parentFolderId` (or tab root when null). Never deletes media files.
     */
    fun deleteFolderReparenting(
        folders: List<PodcastFolder>,
        folderId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<PodcastFolder> {
        val target = folders.firstOrNull { it.id == folderId } ?: return folders
        val nextParentId = target.parentFolderId?.takeIf { pid -> pid != folderId && folders.any { it.id == pid } }
        return folders
            .filterNot { it.id == folderId }
            .map { folder ->
                when {
                    folder.parentFolderId == folderId -> {
                        folder.copy(parentFolderId = nextParentId, updatedAtMs = nowMs)
                    }
                    nextParentId != null && folder.id == nextParentId && target.itemKeys.isNotEmpty() -> {
                        val merged = (folder.itemKeys + target.itemKeys).distinct()
                        if (merged.size == folder.itemKeys.size) folder
                        else folder.copy(itemKeys = merged, updatedAtMs = nowMs)
                    }
                    else -> folder
                }
            }
    }

    fun childrenOf(folders: List<PodcastFolder>, parentFolderId: String?): List<PodcastFolder> {
        val existingIds = folders.mapTo(HashSet(folders.size)) { it.id }
        return if (parentFolderId == null) {
            folders.filter { it.parentFolderId == null || it.parentFolderId !in existingIds }
        } else {
            folders.filter { it.parentFolderId == parentFolderId }
        }
    }

    fun breadcrumbPath(folders: List<PodcastFolder>, folderId: String?): List<PodcastFolder> {
        if (folderId.isNullOrBlank()) return emptyList()
        val byId = folders.associateBy { it.id }
        val chain = ArrayList<PodcastFolder>()
        val visited = HashSet<String>()
        var curId: String? = folderId
        while (!curId.isNullOrBlank() && visited.add(curId)) {
            val node = byId[curId] ?: break
            chain.add(node)
            curId = node.parentFolderId
        }
        return chain.asReversed()
    }

    fun breadcrumbLabel(folders: List<PodcastFolder>, folderId: String?): String =
        breadcrumbPath(folders, folderId).joinToString(" / ") { it.name }

    fun allReferencedItemKeys(folders: List<PodcastFolder>): Set<String> {
        if (folders.isEmpty()) return emptySet()
        val out = HashSet<String>()
        for (folder in folders) {
            out.addAll(folder.itemKeys)
        }
        return out
    }

    fun totalItemCountIncludingDescendants(
        folders: List<PodcastFolder>,
        folderId: String,
        validItemKeys: Set<String>? = null,
    ): Int {
        val ids = descendantIds(folders, folderId) + folderId
        val items = HashSet<String>()
        for (folder in folders) {
            if (folder.id !in ids) continue
            for (k in folder.itemKeys) {
                if (validItemKeys == null || k in validItemKeys) {
                    items.add(k)
                }
            }
        }
        return items.size
    }
}

data class StructuredVideoCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class StructuredMusicCue(
    val startMs: Long,
    val endMs: Long,
    val original: String,
    val english: String,
    val transliteration: String,
)

@Serializable
data class SubtitleRetranslateOptions(
    val sourceLang: String = "auto",
    val cleanAudio: Boolean = false,
    val vocalBoost: Boolean = false,
    val includeOriginal: Boolean = false,
    val modelId: String = WhisperModels.DEFAULT_MODEL_ID,
    val beamSize: Int = 5,
    val initialPrompt: String = "",
    val qualityMode: SubtitleQualityMode = SubtitleQualityMode.FAST,
    val transcribeModelId: String = AiModelCatalog.DEFAULT_ASR_ID,
    val translateModelId: String = AiModelCatalog.DEFAULT_TRANSLATE_ID,
) {
    fun effectiveTranscribeModelId(
        customModels: List<ColabModelRecipe> = emptyList(),
        includeWhisperJav: Boolean = true,
    ): String {
        val candidate = transcribeModelId.takeIf { it.isNotBlank() } ?: modelId
        return AiModelCatalog.normalizeAsrModelId(candidate, customModels, includeWhisperJav = includeWhisperJav)
    }
}

@Serializable
data class MediaClipSection(
    val startSec: Int? = null,
    val endSec: Int? = null,
) {
    val hasBounds: Boolean
        get() = startSec != null || endSec != null

    val isValid: Boolean
        get() {
            val s = startSec
            val e = endSec
            if (s != null && s < 0) return false
            if (e != null && e <= 0) return false
            if (s != null && e != null && e <= s) return false
            return true
        }

    fun toYtDlpSectionArg(): String? {
        if (!hasBounds || !isValid) return null
        val startPart = startSec?.let { formatHms(it) } ?: "00:00:00"
        val endPart = endSec?.let { formatHms(it) } ?: "inf"
        return "*$startPart-$endPart"
    }

    fun displaySummary(): String {
        if (!hasBounds || !isValid) return ""
        val s = startSec?.let { formatHms(it) } ?: "Start"
        val e = endSec?.let { formatHms(it) } ?: "End"
        return "$s – $e"
    }

    companion object {
        fun formatHms(totalSeconds: Int): String {
            val clamped = totalSeconds.coerceAtLeast(0)
            val h = clamped / 3600
            val m = (clamped % 3600) / 60
            val s = clamped % 60
            return java.lang.String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
        }

        private fun parseGroupSeconds(
            hrRaw: String,
            minRaw: String,
            secRaw: String,
            label: String,
        ): Pair<Int?, String?> {
            val hStr = hrRaw.trim()
            val mStr = minRaw.trim()
            val sStr = secRaw.trim()
            if (hStr.isEmpty() && mStr.isEmpty() && sStr.isEmpty()) {
                return null to null
            }
            val h = if (hStr.isEmpty()) 0 else hStr.toIntOrNull()
                ?: return null to "$label hours must be a number"
            val m = if (mStr.isEmpty()) 0 else mStr.toIntOrNull()
                ?: return null to "$label minutes must be a number"
            val s = if (sStr.isEmpty()) 0 else sStr.toIntOrNull()
                ?: return null to "$label seconds must be a number"
            if (h < 0 || m < 0 || s < 0) {
                return null to "$label time cannot be negative"
            }
            if (m >= 60 || s >= 60) {
                return null to "$label Min and Sec must be 0–59"
            }
            return ((h * 3600) + (m * 60) + s) to null
        }

        fun validateDraft(
            enabled: Boolean,
            startH: String,
            startM: String,
            startS: String,
            endH: String,
            endM: String,
            endS: String,
        ): Pair<MediaClipSection?, String?> {
            if (!enabled) return null to null
            val (startSec, startErr) = parseGroupSeconds(startH, startM, startS, "Start")
            if (startErr != null) return null to startErr
            val (endSec, endErr) = parseGroupSeconds(endH, endM, endS, "End")
            if (endErr != null) return null to endErr

            if (startSec == null && endSec == null) {
                return null to null
            }
            if (endSec != null && endSec <= 0) {
                return null to "End time must be greater than 0"
            }
            if (startSec != null && endSec != null && endSec <= startSec) {
                return null to "End time must be after Start time"
            }
            return MediaClipSection(startSec = startSec, endSec = endSec) to null
        }
    }
}

data class MediaClipDraftState(
    val enabled: Boolean = false,
    val startH: String = "",
    val startM: String = "",
    val startS: String = "",
    val endH: String = "",
    val endM: String = "",
    val endS: String = "",
) {
    fun resolve(): Pair<MediaClipSection?, String?> = MediaClipSection.validateDraft(
        enabled = enabled,
        startH = startH,
        startM = startM,
        startS = startS,
        endH = endH,
        endM = endM,
        endS = endS,
    )
}

object QueuePaginationHelpers {
    const val PAGE_SIZE = 20

    fun sliceVisible(jobs: List<QueuedJobItem>, visibleLimit: Int): List<QueuedJobItem> {
        if (jobs.isEmpty()) return emptyList()
        return jobs.take(visibleLimit.coerceAtLeast(PAGE_SIZE))
    }

    fun mergeUniquePlaylistTracks(existingIds: List<String>, newTrackIds: List<String>): List<String> {
        if (newTrackIds.isEmpty()) return existingIds
        val seen = existingIds.toHashSet()
        val additions = ArrayList<String>(newTrackIds.size)
        for (id in newTrackIds) {
            if (id.isNotBlank() && seen.add(id)) {
                additions.add(id)
            }
        }
        return if (additions.isEmpty()) existingIds else existingIds + additions
    }
}

@Serializable
data class QueuedJobItem(
    val queueId: String,
    val rawUrl: String,
    val normalizedUrl: String,
    val titleSlug: String,
    val sourceLang: String = "auto",
    val mode: WorkflowMode = WorkflowMode.WATCH_NOW,
    val fromExternalShare: Boolean = false,
    val videoMaxHeight: Int = 720,
    val subtitleOptions: SubtitleRetranslateOptions = SubtitleRetranslateOptions(),
    val playlistGroupName: String? = null,
    val playlistSourceUrl: String? = null,
    val playlistItemIndex: Int = 0,
    val playlistItemTotal: Int = 0,
    val enqueuedAtMs: Long = System.currentTimeMillis(),
    val clipSection: MediaClipSection? = null,
    val audioQualityOverride: AudioQualityPreference? = null,
    val targetDestination: MediaDownloadDestination? = null,
    val targetFolderId: String? = null,
)

data class ReadyQueuedOffer(
    val queueId: String,
    val packId: String,
    val titleSlug: String,
    val cueCount: Int,
    val origCueCount: Int = 0,
    val detectedOrigLang: String? = null,
    val isLiveStreaming: Boolean = false,
    val isComplete: Boolean = false,
    val playableVideoSource: String,
    val playableAudioSource: String? = null,
    val enSrtPath: String? = null,
    val origSrtPath: String? = null,
)

@Serializable
data class SavedPack(
    val id: String = "",
    val titleSlug: String,
    val folderName: String = "",
    val sourceUrl: String,
    val sourceLang: String,
    val detectedLang: String? = null,
    val isLocalVideo: Boolean = false,
    val cueCount: Int = 0,
    val origCueCount: Int = 0,
    val videoResolution: Int = 720,
    val mp4DisplayPath: String? = null,
    val mp4UriString: String? = null,
    val audioDisplayPath: String? = null,
    val audioUriString: String? = null,
    val internalAudioPath: String? = null,
    val audioExt: String? = null,
    val audioQualityLabel: String? = null,
    val audioFormatId: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val uploadYear: String? = null,
    val uploadDate: String? = null,
    val durationMs: Long = 0L,
    val availableAudioFormats: List<AudioFormatOption> = emptyList(),
    val availableVideoHeights: List<Int> = emptyList(),
    val srtDisplayPath: String? = null,
    val enSrtUriString: String? = null,
    val enAssUriString: String? = null,
    val enVttUriString: String? = null,
    val origSrtDisplayPath: String? = null,
    val origSrtUriString: String? = null,
    val origAssUriString: String? = null,
    val origVttUriString: String? = null,
    val internalEnSrtPath: String? = null,
    val internalOrigSrtPath: String? = null,
    val internalLyricsPath: String? = null,
    val internalVideoPath: String? = null,
    val thumbnailUrl: String? = null,
    val thumbnailPath: String? = null,
    val playlistGroupName: String? = null,
    val playlistSourceUrl: String? = null,
    val isCancelled: Boolean = false,
    val isError: Boolean = false,
    val errorSummary: String? = null,
    val createdAtMs: Long,
    val isHiddenInVault: Boolean = false,
    val vaultId: String? = null,
    val vaultVideoPath: String? = null,
    val vaultSubtitlePaths: Map<String, String> = emptyMap(),
    val originalPublicUri: String? = null,
    val originalDisplayName: String? = null,
    val originalMimeType: String? = null,
    val failedDownloadUrl: String? = null,
    val failedOutputPath: String? = null,
    val failedFormatId: String? = null,
    val failedMaxHeight: Int = 720,
    val failedIsAudio: Boolean = false,
    val failedProgressPercent: Int = -1,
) {
    val effectiveId: String
        get() = id.ifBlank { "${folderName.ifBlank { titleSlug }}_$createdAtMs" }

    val effectiveFolder: String
        get() = folderName.ifBlank { titleSlug.take(42).trim('_').ifBlank { "SUBCOLAB_Video" } }

    val displayName: String
        get() = titleSlug.replace('_', ' ').trim().ifBlank { effectiveFolder.replace('_', ' ') }

    val hasVideo: Boolean
        get() = !mp4UriString.isNullOrBlank() ||
            !internalVideoPath.isNullOrBlank() ||
            !vaultVideoPath.isNullOrBlank() ||
            isLocalVideo

    val hasAudioTrack: Boolean
        get() = !audioUriString.isNullOrBlank() || !internalAudioPath.isNullOrBlank()

    val hasSubtitles: Boolean
        get() = (cueCount > 0 || origCueCount > 0) && (
            !srtDisplayPath.isNullOrBlank() ||
                !enAssUriString.isNullOrBlank() ||
                !internalEnSrtPath.isNullOrBlank() ||
                !origSrtDisplayPath.isNullOrBlank() ||
                !origAssUriString.isNullOrBlank() ||
                !internalOrigSrtPath.isNullOrBlank() ||
                vaultSubtitlePaths.isNotEmpty()
            )

    val effectiveLyricsPath: String?
        get() = internalLyricsPath?.takeIf { it.isNotBlank() }
            ?: internalEnSrtPath?.takeIf { it.isNotBlank() }
            ?: internalOrigSrtPath?.takeIf { it.isNotBlank() }
            ?: vaultSubtitlePaths["en"]?.takeIf { it.isNotBlank() }
            ?: vaultSubtitlePaths["orig"]?.takeIf { it.isNotBlank() }

    val hasResumableFailedDownload: Boolean
        get() = (isCancelled || isError) &&
            !failedDownloadUrl.isNullOrBlank() &&
            !failedOutputPath.isNullOrBlank()
}

@Serializable
data class SavedAudioFolder(
    val treeUriString: String,
    val displayName: String,
    val addedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class AudioPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList(),
    val sourcePlaylistUrl: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class AudioTrackItem(
    val id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val year: String? = null,
    val uploadDate: String? = null,
    val durationMs: Long = 0L,
    val uriString: String,
    val filePath: String? = null,
    val coverArtPath: String? = null,
    val ext: String = "opus",
    val qualityLabel: String? = null,
    val sourceUrl: String? = null,
    val packId: String? = null,
    val lyricsPath: String? = null,
    val isFromSubcolab: Boolean = true,
    val folderLabel: String? = null,
    val playlistGroupName: String? = null,
    val createdAtMs: Long = 0L,
    val isPodcast: Boolean = false,
    val resumePositionMs: Long = 0L,
    val lastPlayedAtMs: Long = 0L,
    val isPodcastCompleted: Boolean = false,
    val matchKeys: Set<String> = emptySet(),
    val isVideo: Boolean = false,
) {
    val hasLyrics: Boolean
        get() = !lyricsPath.isNullOrBlank()
}

data class MediaDeleteOutcome(
    val removedFromApp: Boolean,
    val deletedFromDeviceStorage: Boolean,
    val pendingSystemDeleteUris: List<String> = emptyList(),
    val message: String = "",
)

data class AudioScanStatus(
    val isScanning: Boolean = false,
    val message: String? = null,
    val trackCount: Int = 0,
)

enum class AudioBrowseMode(val label: String) {
    RECENT("Recent"),
    ALL_SONGS("All Songs"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

data class LyricsLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class LyricsCueGroup(
    val startMs: Long,
    val endMs: Long,
    val originalText: String? = null,
    val englishText: String? = null,
    val translitText: String? = null,
)

enum class LyricsVariant(val label: String) {
    ALL_INTERLEAVED("All (3 Lines)"),
    ORIGINAL("Original"),
    ENGLISH_TRANSLATION("English"),
    ENGLISH_TRANSLITERATION("Transliteration"),
}

data class TrackLyricsState(
    val trackId: String,
    val isLoading: Boolean = false,
    val isSearchingOnline: Boolean = false,
    val isGeneratingWhisper: Boolean = false,
    val isEnrichingLyrics: Boolean = false,
    val notFoundOnline: Boolean = false,
    val sourceLabel: String? = null,
    val errorMessage: String? = null,
    val whisperStatusText: String? = null,
    val enrichStatusText: String? = null,
    val activeVariant: LyricsVariant = LyricsVariant.ORIGINAL,
    val variantLines: Map<LyricsVariant, List<LyricsLine>> = emptyMap(),
) {
    val currentLines: List<LyricsLine>
        get() = variantLines[activeVariant]
            ?: variantLines[LyricsVariant.ORIGINAL]
            ?: variantLines.values.firstOrNull { it.isNotEmpty() }
            ?: emptyList()

    val hasAnyLyrics: Boolean
        get() = variantLines.values.any { it.isNotEmpty() }
}

object AudioLibraryHelpers {
    fun canModifyPackDuringJob(
        isJobRunning: Boolean,
        activeRunningPackId: String?,
        targetPackId: String?,
    ): Boolean {
        if (!isJobRunning) return true
        val active = activeRunningPackId?.takeIf { it.isNotBlank() } ?: return true
        val target = targetPackId?.takeIf { it.isNotBlank() } ?: return true
        return active != target
    }

    fun findMetadataOverride(
        keys: Set<String>,
        overrides: Map<String, AudioMetadataOverride>,
    ): AudioMetadataOverride? {
        if (keys.isEmpty() || overrides.isEmpty()) return null
        return keys.firstOrNull { it.startsWith("pack:") }?.let { overrides[it] }
            ?: keys.firstOrNull { it.startsWith("id:") }?.let { overrides[it] }
            ?: keys.firstOrNull { it.startsWith("uri:") }?.let { overrides[it] }
            ?: keys.firstNotNullOfOrNull { overrides[it] }
    }

    fun applyMetadataOverride(
        track: AudioTrackItem,
        override: AudioMetadataOverride?,
    ): AudioTrackItem {
        if (override == null) return track
        val newTitle = override.title?.trim()?.takeIf { it.isNotBlank() } ?: track.title
        val newArtist = when (val a = override.artist) {
            null -> track.artist
            else -> a.trim().takeIf { it.isNotBlank() }
        }
        val newAlbum = when (val al = override.album) {
            null -> track.album
            else -> al.trim().takeIf { it.isNotBlank() }
        }
        val newYear = when (val y = override.year) {
            null -> track.year
            else -> y.trim().takeIf { it.isNotBlank() }
        }
        return track.copy(
            title = newTitle,
            artist = newArtist,
            album = newAlbum,
            year = newYear,
        )
    }

    private val ARTIST_SPLIT_REGEX = Regex(
        """\s*(?:[,;•]|\s+&\s+|\s+/\s+|\s+(?:feat\.?|ft\.?|featuring|with|vs\.?)\s+)\s*""",
        RegexOption.IGNORE_CASE,
    )

    fun parseArtistTokens(rawArtist: String?): List<String> {
        val raw = rawArtist?.trim().orEmpty()
        if (raw.isBlank() || raw.equals("SUBCOLAB", ignoreCase = true)) {
            return listOf("Unknown Artist")
        }
        val parts = raw.split(ARTIST_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("SUBCOLAB", ignoreCase = true) }
        if (parts.isEmpty()) return listOf("Unknown Artist")
        val seenLower = HashSet<String>()
        val deduped = ArrayList<String>(parts.size)
        for (p in parts) {
            if (seenLower.add(p.lowercase())) {
                deduped.add(p)
            }
        }
        return deduped.ifEmpty { listOf("Unknown Artist") }
    }

    fun groupTracksByArtist(tracks: List<AudioTrackItem>): List<Pair<String, List<AudioTrackItem>>> {
        val displayNames = LinkedHashMap<String, String>()
        val grouped = LinkedHashMap<String, MutableList<AudioTrackItem>>()
        for (track in tracks) {
            val tokens = parseArtistTokens(track.artist)
            for (token in tokens) {
                val key = token.lowercase()
                displayNames.putIfAbsent(key, token)
                val bucket = grouped.getOrPut(key) { ArrayList() }
                if (bucket.none { it.id == track.id }) {
                    bucket.add(track)
                }
            }
        }
        return grouped.entries
            .sortedWith(
                compareBy<Map.Entry<String, MutableList<AudioTrackItem>>> { it.key == "unknown artist" }
                    .thenBy { displayNames[it.key]?.lowercase().orEmpty() },
            )
            .map { (key, list) -> (displayNames[key] ?: "Unknown Artist") to list.toList() }
    }

    fun buildInterleavedLyricsGroups(
        origLines: List<LyricsLine>,
        enLines: List<LyricsLine>,
        translitLines: List<LyricsLine>,
    ): List<LyricsCueGroup> {
        val baseLines = when {
            origLines.isNotEmpty() -> origLines
            enLines.isNotEmpty() -> enLines
            else -> translitLines
        }
        if (baseLines.isEmpty()) return emptyList()

        val hasTiming = baseLines.any { it.startMs >= 0L }
        if (!hasTiming) {
            val maxSize = maxOf(origLines.size, enLines.size, translitLines.size)
            return (0 until maxSize).mapNotNull { i ->
                val o = origLines.getOrNull(i)?.text?.takeIf { it.isNotBlank() }
                val e = enLines.getOrNull(i)?.text?.takeIf { it.isNotBlank() }
                val t = translitLines.getOrNull(i)?.text?.takeIf { it.isNotBlank() }
                if (o == null && e == null && t == null) null
                else LyricsCueGroup(startMs = -1L, endMs = -1L, originalText = o, englishText = e, translitText = t)
            }
        }

        fun findBestMatch(targetStart: Long, targetEnd: Long, candidates: List<LyricsLine>, fallbackIdx: Int): String? {
            if (candidates.isEmpty()) return null
            // 1. Exact or near-exact start timestamp
            val exact = candidates.minByOrNull { kotlin.math.abs(it.startMs - targetStart) }
            if (exact != null && kotlin.math.abs(exact.startMs - targetStart) <= 450L) {
                return exact.text.takeIf { it.isNotBlank() }
            }
            // 2. Maximum interval overlap
            val overlapping = candidates.mapNotNull { cand ->
                if (cand.startMs < 0L || cand.endMs < cand.startMs) return@mapNotNull null
                val overlap = minOf(targetEnd, cand.endMs) - maxOf(targetStart, cand.startMs)
                if (overlap > 0L) cand to overlap else null
            }.maxByOrNull { it.second }?.first
            if (overlapping != null) return overlapping.text.takeIf { it.isNotBlank() }
            // 3. Nearest cue within 2.5s
            if (exact != null && kotlin.math.abs(exact.startMs - targetStart) <= 2_500L) {
                return exact.text.takeIf { it.isNotBlank() }
            }
            // 4. Positional fallback only if same list size and timing sparse
            return if (candidates.size == baseLines.size) {
                candidates.getOrNull(fallbackIdx)?.text?.takeIf { it.isNotBlank() }
            } else null
        }

        return baseLines.mapIndexed { idx, base ->
            val origTxt = if (origLines === baseLines) base.text.takeIf { it.isNotBlank() }
            else findBestMatch(base.startMs, base.endMs, origLines, idx)
            val enTxt = if (enLines === baseLines) base.text.takeIf { it.isNotBlank() }
            else findBestMatch(base.startMs, base.endMs, enLines, idx)
            val trTxt = if (translitLines === baseLines) base.text.takeIf { it.isNotBlank() }
            else findBestMatch(base.startMs, base.endMs, translitLines, idx)
            LyricsCueGroup(
                startMs = base.startMs,
                endMs = maxOf(base.endMs, base.startMs + 200L),
                originalText = origTxt,
                englishText = enTxt,
                translitText = trTxt,
            )
        }
    }
}

data class MusicPlaybackState(
    val currentTrack: AudioTrackItem? = null,
    val queue: List<AudioTrackItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val isPrepared: Boolean = false,
    val isPreparing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val lyrics: List<LyricsLine> = emptyList(),
    val statusNotice: String? = null,
    val activeAudiobookId: String? = null,
    val activeAudiobookChapterIndex: Int = 0,
    val sleepTimerPreset: SleepTimerPreset = SleepTimerPreset.OFF,
    val sleepTimerRemainingMs: Long = 0L,
    val volumeBoostActive: Boolean = false,
) {
    val isActiveSession: Boolean
        get() = currentTrack != null && (isPlaying || isPaused || isPrepared || isPreparing)
}

@Serializable
data class PersistedJobSession(
    val currentUrl: String = "",
    val titleSlug: String = "SUBCOLAB_Translated_Video",
    val sourceLang: String = "auto",
    val mode: WorkflowMode = WorkflowMode.DOWNLOAD_AND_TRANSLATE,
    val cueCount: Int = 0,
    val origCueCount: Int = 0,
    val detectedOrigLang: String? = null,
    val completedChunks: List<ChunkRange> = emptyList(),
    val liveSrtPath: String? = null,
    val liveOrigSrtPath: String? = null,
    val playableVideoSource: String? = null,
    val selectedLocalVideoName: String? = null,
    val savedPacks: List<SavedPack> = emptyList(),
    val playlists: List<AudioPlaylist> = emptyList(),
    val wasCompleted: Boolean = false,
    val resumeFromSec: Double = 0.0,
)

enum class SavePackStatus {
    IDLE,
    SAVING,
    SAVED,
    ERROR,
}

@Serializable
data class VideoChunkInfo(
    val index: Int,
    val path: String,
    val startSec: Double,
    val endSec: Double,
)

enum class BatchItemStatus(val label: String) {
    QUEUED("Queued"),
    EXTRACTING_AUDIO("Preparing Audio"),
    TRANSLATING("Translating"),
    COMPLETED("Done"),
    FAILED("Failed"),
    SKIPPED("Skipped"),
}

data class BatchSubtitleItem(
    val packId: String,
    val title: String,
    val status: BatchItemStatus = BatchItemStatus.QUEUED,
    val progressText: String? = null,
    val errorMessage: String? = null,
    val cueCount: Int = 0,
    val isHiddenInVault: Boolean = false,
)

data class BatchSubtitleState(
    val isRunning: Boolean = false,
    val isCancelled: Boolean = false,
    val items: List<BatchSubtitleItem> = emptyList(),
    val currentPrepPackId: String? = null,
    val currentPrepStatus: String? = null,
    val currentGpuPackId: String? = null,
    val currentGpuStatus: String? = null,
    val options: SubtitleRetranslateOptions = SubtitleRetranslateOptions(),
    val startedAtMs: Long = 0L,
) {
    val totalCount: Int get() = items.size
    val completedCount: Int get() = items.count { it.status == BatchItemStatus.COMPLETED }
    val failedCount: Int get() = items.count { it.status == BatchItemStatus.FAILED }
    val skippedCount: Int get() = items.count { it.status == BatchItemStatus.SKIPPED }
    val doneCount: Int
        get() = items.count {
            it.status == BatchItemStatus.COMPLETED ||
                it.status == BatchItemStatus.FAILED ||
                it.status == BatchItemStatus.SKIPPED
        }
    val hasVisibleBanner: Boolean
        get() = isRunning || items.isNotEmpty()
}

enum class SettingsTarget {
    NONE,
    COLAB_AUTH,
}

data class JobProgressState(
    val phase: JobPhase = JobPhase.IDLE,
    val statusMessage: String = "Ready",
    val detailMessage: String = "",
    val currentUrl: String = "",
    val titleSlug: String = "SUBCOLAB_Translated_Video",
    val sourceLang: String = "auto",
    val detectedOrigLang: String? = null,
    val mode: WorkflowMode = WorkflowMode.DOWNLOAD_AND_TRANSLATE,
    val cueCount: Int = 0,
    val origCueCount: Int = 0,
    val completedChunks: List<ChunkRange> = emptyList(),
    val playableChunks: List<VideoChunkInfo> = emptyList(),
    val isChunkDownloadComplete: Boolean = false,
    val totalDurationSec: Double = 0.0,
    val isStitching: Boolean = false,
    val chunkDownloadStatus: String? = null,
    val isGpuWarm: Boolean = false,
    val gpuRuntimeLabel: String? = null,
    val isPlayerReady: Boolean = false,
    val isReadyPromptVisible: Boolean = false,
    val fromExternalShare: Boolean = false,
    val selectedLocalVideoName: String? = null,
    val translationProgressText: String? = null,
    val liveSrtPath: String? = null,
    val liveOrigSrtPath: String? = null,
    val playableVideoSource: String? = null,
    val playableAudioSource: String? = null,
    val isLiveStreaming: Boolean = false,
    val activePackId: String? = null,
    val savePackStatus: SavePackStatus = SavePackStatus.IDLE,
    val saveProgressPercent: Int = 0,
    val saveStatusText: String? = null,
    val errorMessage: String? = null,
    val requiresColabAuth: Boolean = false,
    val savedPacks: List<SavedPack> = emptyList(),
    val playlists: List<AudioPlaylist> = emptyList(),
    val logTail: List<String> = emptyList(),
    val resumeFromSec: Double = 0.0,
    val queuedJobs: List<QueuedJobItem> = emptyList(),
    val readyQueuedOffers: List<ReadyQueuedOffer> = emptyList(),
    val activeJobQueueId: String? = null,
    val isActiveJobQueued: Boolean = false,
    val activeCoverArtPath: String? = null,
    val activeArtist: String? = null,
    val activeIsAudioOnly: Boolean = false,
    val downloadPercent: Int = -1,
    val downloadSpeedText: String? = null,
    val downloadEtaText: String? = null,
    val playlistItemIndex: Int = 0,
    val playlistItemTotal: Int = 0,
    val bannerEventId: String? = null,
) {
    val resumableFromSec: Double
        get() = maxOf(
            resumeFromSec,
            completedChunks.maxOfOrNull { it.endSec } ?: 0.0,
        )
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    SOFT_DARK("Soft Dark"),
    LIGHT("Light"),
    DARK("Dark"),
}

@Serializable
data class AppSettings(
    val cleanAudio: Boolean = false,
    val modelId: String = WhisperModels.DEFAULT_MODEL_ID,
    val useCustomTunnel: Boolean = false,
    val customTunnelUrl: String = "",
    val customTunnelToken: String = "",
    val customOauthClientId: String = "",
    val customOauthClientSecret: String = "",
    val hasCookiesFile: Boolean = false,
    val subtitleFontSize: Int = 46,
    val subtitleDelaySec: Float = 0f,
    val subtitleBorderSize: Int = 3,
    val subtitleBoxEnabled: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val quickTipsDismissed: Boolean = false,
    val customAudioFolders: List<SavedAudioFolder> = emptyList(),
    val audioQualityPreference: AudioQualityPreference = AudioQualityPreference.BEST_OPUS,
    val floatingBarOpacity: Float = 0.92f,
    val processingEngine: ProcessingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
    val subtitleQualityMode: SubtitleQualityMode = SubtitleQualityMode.FAST,
    val preferColabOver10Min: Boolean = false,
    val preferColabThresholdMin: Int = 10,
    val raceWhenColabWarm: Boolean = false,
    val hasGeminiApiKey: Boolean = false,
    val defaultSourceLang: String = "auto",
    val autoOpenPlayerOnReady: Boolean = true,
    val defaultVideoMaxHeight: Int = 720,
    val defaultVocalBoost: Boolean = false,
    val defaultHighPrecisionBeam: Boolean = false,
    val defaultIncludeOriginalSubs: Boolean = false,
    val playerSeekStepSec: Int = 10,
    val floatingMusicBarEnabled: Boolean = true,
    val podcastAutoResumeEnabled: Boolean = true,
    val transcribeModelId: String = AiModelCatalog.DEFAULT_ASR_ID,
    val translateModelId: String = AiModelCatalog.DEFAULT_TRANSLATE_ID,
    val allowCloudFallbackForLocalModels: Boolean = false,
    val strictUncensoredLocal: Boolean = false,
    val turboMultiStreamEnabled: Boolean = false,
    val nonYoutubeStreamCount: Int = 8,
    val autoResumeEnabled: Boolean = true,
    val whisperJavUnlocked: Boolean = false,
    val whisperJavVersion: String = AiModelCatalog.DEFAULT_WHISPERJAV_VERSION,
) {
    val resolvedPreferColabThresholdMin: Int
        get() = preferColabThresholdMin.coerceIn(1, 1440)

    val resolvedNonYoutubeStreamCount: Int
        get() = when (nonYoutubeStreamCount) {
            4 -> 4
            6 -> 6
            else -> 8
        }
}

/**
 * Independent execution lanes so local/batch `yt-dlp` downloads never block Colab GPU
 * subtitle generation (and vice versa) unless targeting the exact same downloading file.
 */
data class JobLaneStatus(
    val isLocalDownloadActive: Boolean = false,
    val isColabJobActive: Boolean = false,
    val isFfmpegJobActive: Boolean = false,
    val activeLocalDownloadPackId: String? = null,
) {
    val anyActive: Boolean
        get() = isLocalDownloadActive || isColabJobActive || isFfmpegJobActive

    fun canStartColabSubtitles(targetPackIds: Collection<String> = emptyList()): Boolean {
        if (isColabJobActive) return false
        val dlId = activeLocalDownloadPackId?.takeIf { it.isNotBlank() }
        if (isLocalDownloadActive && dlId != null && dlId in targetPackIds) return false
        return true
    }

    fun canStartLocalDownload(targetPackId: String? = null): Boolean {
        if (!isLocalDownloadActive) return true
        return false
    }
}

/**
 * Pure JVM-testable canonical identity & deduplication helper used across scans,
 * `+` in-tab imports, virtual `Move to…` operations, and folder `itemKeys` storage.
 */
object CanonicalMediaIdentity {
    fun normalizeUriOrPath(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val noFragment = trimmed.substringBefore('#').trim()
        return noFragment
            .replace('\\', '/')
            .trimEnd('/')
            .lowercase()
            .takeIf { it.isNotEmpty() }
    }

    fun fallbackNameSizeKey(displayName: String?, fileSizeBytes: Long): String? {
        if (fileSizeBytes <= 0L) return null
        val base = displayName
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return "ns:$base|$fileSizeBytes"
    }

    fun buildKeysForCandidate(
        uriString: String?,
        filePath: String?,
        displayName: String?,
        fileSizeBytes: Long = 0L,
    ): Set<String> {
        val keys = LinkedHashSet<String>()
        normalizeUriOrPath(filePath)?.let { keys.add("path:$it") }
        normalizeUriOrPath(uriString)?.let { norm ->
            keys.add("uri:$norm")
            if (norm.startsWith("file://")) {
                keys.add("path:${norm.removePrefix("file://")}")
            }
        }
        fallbackNameSizeKey(displayName, fileSizeBytes)?.let { keys.add(it) }
        return keys
    }

    fun deduplicateFolderItemKeys(keys: List<String>): List<String> {
        if (keys.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>(keys.size)
        for (raw in keys) {
            val clean = raw.trim()
            if (clean.isNotEmpty()) seen.add(clean)
        }
        return seen.toList()
    }

    fun deduplicateTracks(tracks: List<AudioTrackItem>): List<AudioTrackItem> {
        if (tracks.size <= 1) return tracks
        val seenIds = HashSet<String>(tracks.size)
        val seenCanonical = HashSet<String>(tracks.size * 2)
        val result = ArrayList<AudioTrackItem>(tracks.size)
        for (tr in tracks) {
            val idKey = tr.id.trim()
            if (idKey.isNotEmpty() && idKey in seenIds) continue
            val canonKeys = buildKeysForCandidate(
                uriString = tr.uriString,
                filePath = tr.filePath,
                displayName = tr.title,
                fileSizeBytes = 0L,
            ).toMutableSet()
            tr.matchKeys.forEach { mk ->
                if (mk.startsWith("canon:") && mk.contains('|')) canonKeys.add(mk)
                if (mk.startsWith("pack:")) canonKeys.add(mk)
            }
            if (canonKeys.any { it in seenCanonical }) continue
            if (idKey.isNotEmpty()) seenIds.add(idKey)
            seenCanonical.addAll(canonKeys)
            result.add(tr)
        }
        return result
    }

    fun deduplicatePacks(packs: List<SavedPack>): List<SavedPack> {
        if (packs.size <= 1) return packs
        val seenIds = HashSet<String>(packs.size)
        val seenUris = HashSet<String>(packs.size * 2)
        val result = ArrayList<SavedPack>(packs.size)
        for (pack in packs) {
            val id = pack.effectiveId.trim()
            if (id.isNotEmpty() && id in seenIds) continue
            val uriKeys = LinkedHashSet<String>()
            if (pack.isLocalVideo) {
                normalizeUriOrPath(pack.mp4UriString)?.let { uriKeys.add("uri:$it") }
                normalizeUriOrPath(pack.sourceUrl)?.let { uriKeys.add("uri:$it") }
                normalizeUriOrPath(pack.originalPublicUri)?.let { uriKeys.add("uri:$it") }
            }
            if (uriKeys.isNotEmpty() && uriKeys.any { it in seenUris }) continue
            if (id.isNotEmpty()) seenIds.add(id)
            seenUris.addAll(uriKeys)
            result.add(pack)
        }
        return result
    }

    fun keysOverlap(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        return a.any { it in b }
    }
}

/**
 * Pure JVM-testable atomic state purge helper ensuring deleting an item/pack clears
 * EVERY folder reference, override, resume timestamp, recent history entry, and cold-launch pointer.
 */
object ItemStatePurgeHelper {
    fun purgeFromLibraryPrefs(
        prefs: LibraryPrefsState,
        targetIds: Set<String> = emptySet(),
        targetMatchKeys: Set<String> = emptySet(),
        targetFolderKeys: Set<String> = emptySet(),
        clearHiddenKeys: Boolean = false,
    ): LibraryPrefsState {
        val cleanIds = targetIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanMatchKeys = targetMatchKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanFolderKeys = LinkedHashSet<String>().apply {
            targetFolderKeys.map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
            cleanIds.forEach { add(it) }
        }

        val allTokens = LinkedHashSet<String>().apply {
            addAll(cleanIds)
            addAll(cleanMatchKeys)
            addAll(cleanFolderKeys)
        }
        if (allTokens.isEmpty()) return prefs

        fun keyMatches(storedKey: String): Boolean {
            if (storedKey in allTokens) return true
            if (storedKey.startsWith("abook:")) {
                val bookIdPart = storedKey.removePrefix("abook:").substringBefore(':')
                if (bookIdPart.isNotEmpty() && (bookIdPart in cleanIds || "abook:$bookIdPart" in allTokens)) {
                    return true
                }
            }
            val colonStripped = storedKey.substringAfter(':', storedKey)
            return colonStripped in cleanIds ||
                cleanMatchKeys.any { mk ->
                    mk == storedKey ||
                        (mk.startsWith("id:") && storedKey == mk.removePrefix("id:")) ||
                        (mk.startsWith("pack:") && storedKey == mk.removePrefix("pack:")) ||
                        (mk.startsWith("uri:") && storedKey == mk.removePrefix("uri:"))
                }
        }

        val nextPodcastKeys = prefs.podcastKeys.filterNot(::keyMatches).toSet()
        val nextHiddenKeys = if (clearHiddenKeys) {
            prefs.hiddenAudioKeys.filterNot(::keyMatches).toSet()
        } else {
            prefs.hiddenAudioKeys
        }
        val nextResume = prefs.podcastResume.filterKeys { !keyMatches(it) }
        val nextMetadata = prefs.metadataOverrides.filterKeys { !keyMatches(it) }
        val nextRecent = prefs.recentTracks.filterKeys { !keyMatches(it) }
        val nextRemovedRecent = prefs.removedRecentKeys.filterNot(::keyMatches).toSet()

        val nextPodcastFolders = prefs.podcastFolders.map { folder ->
            val filtered = CanonicalMediaIdentity.deduplicateFolderItemKeys(
                folder.itemKeys.filterNot { it in cleanFolderKeys || keyMatches(it) },
            )
            if (filtered == folder.itemKeys) folder else folder.copy(itemKeys = filtered)
        }
        val nextVideoFolders = prefs.videoFolders.map { folder ->
            val filtered = CanonicalMediaIdentity.deduplicateFolderItemKeys(
                folder.itemKeys.filterNot { it in cleanFolderKeys || keyMatches(it) },
            )
            if (filtered == folder.itemKeys) folder else folder.copy(itemKeys = filtered)
        }

        val lastMediaKey = prefs.coldLaunchState.lastMediaItemKey
        val clearColdLaunchMedia = lastMediaKey != null && keyMatches(lastMediaKey)
        val nextColdLaunch = if (clearColdLaunchMedia) {
            prefs.coldLaunchState.copy(
                lastMediaItemKey = null,
                lastMediaPositionMs = 0L,
                lastMediaDurationMs = 0L,
                lastMediaType = null,
            )
        } else {
            prefs.coldLaunchState
        }

        val nextAudiobooks = prefs.audiobooks.filterNot { book ->
            book.id in cleanIds ||
                "abook:${book.id}" in allTokens ||
                CanonicalMediaIdentity.keysOverlap(book.matchKeys, allTokens)
        }

        return prefs.copy(
            podcastKeys = nextPodcastKeys,
            hiddenAudioKeys = nextHiddenKeys,
            podcastResume = nextResume,
            metadataOverrides = nextMetadata,
            recentTracks = nextRecent,
            removedRecentKeys = nextRemovedRecent,
            podcastFolders = nextPodcastFolders,
            videoFolders = nextVideoFolders,
            coldLaunchState = nextColdLaunch,
            audiobooks = nextAudiobooks,
        )
    }

    /**
     * Deduplicates exact duplicate keys inside every video & podcast folder and optionally
     * prunes orphaned pack keys (`vpack:<id>`, `pack:<id>`, or known-prefix pack IDs) when [knownPackIds] is supplied.
     */
    fun dedupeAndPruneFolders(
        prefs: LibraryPrefsState,
        knownPackIds: Set<String>? = null,
    ): LibraryPrefsState {
        val nextVideoFolders = prefs.videoFolders.map { folder ->
            val deduped = CanonicalMediaIdentity.deduplicateFolderItemKeys(folder.itemKeys)
            val pruned = if (knownPackIds != null) {
                deduped.filter { key -> key in knownPackIds }
            } else {
                deduped
            }
            if (pruned == folder.itemKeys) folder else folder.copy(itemKeys = pruned)
        }
        val nextPodcastFolders = prefs.podcastFolders.map { folder ->
            val deduped = CanonicalMediaIdentity.deduplicateFolderItemKeys(folder.itemKeys)
            val pruned = if (knownPackIds != null) {
                deduped.filter { key ->
                    when {
                        key.startsWith("vpack:") -> key.removePrefix("vpack:") in knownPackIds
                        key.startsWith("pack:") -> key.removePrefix("pack:") in knownPackIds
                        else -> true // Preserve SAF / MediaStore audio keys even if unmounted or not yet scanned
                    }
                }
            } else {
                deduped
            }
            if (pruned == folder.itemKeys) folder else folder.copy(itemKeys = pruned)
        }
        return if (nextVideoFolders == prefs.videoFolders && nextPodcastFolders == prefs.podcastFolders) {
            prefs
        } else {
            prefs.copy(videoFolders = nextVideoFolders, podcastFolders = nextPodcastFolders)
        }
    }
}

/**
 * Pure JVM-testable spec for the compact in-tab `+` icon button actions on Videos, Podcasts, and Audio.
 */
enum class InTabAddMenuAction(val label: String) {
    ADD_VIDEO("Add Video"),
    ADD_PODCAST("Add Podcast"),
    ADD_MUSIC("Add Music"),
    ADD_AUDIOBOOK("Add Audiobook File"),
    ADD_MULTI_CHAPTER_BOOK("Add Multi-File Book"),
    NEW_FOLDER("New Folder"),
}

object InTabAddMenuSpec {
    fun menuActionsForTab(tab: MainTab): List<InTabAddMenuAction> = when (tab) {
        MainTab.VIDEOS -> listOf(InTabAddMenuAction.ADD_VIDEO, InTabAddMenuAction.NEW_FOLDER)
        MainTab.AUDIOBOOKS -> listOf(InTabAddMenuAction.ADD_AUDIOBOOK, InTabAddMenuAction.ADD_MULTI_CHAPTER_BOOK)
        MainTab.PODCASTS -> listOf(InTabAddMenuAction.ADD_PODCAST, InTabAddMenuAction.NEW_FOLDER)
        MainTab.AUDIO -> listOf(InTabAddMenuAction.ADD_MUSIC)
        else -> emptyList()
    }

    fun mimeTypesForAction(action: InTabAddMenuAction): Array<String> = when (action) {
        InTabAddMenuAction.ADD_VIDEO -> arrayOf("video/*")
        InTabAddMenuAction.ADD_PODCAST -> arrayOf("audio/*", "video/*")
        InTabAddMenuAction.ADD_MUSIC -> arrayOf("audio/*")
        InTabAddMenuAction.ADD_AUDIOBOOK -> arrayOf("audio/*")
        InTabAddMenuAction.ADD_MULTI_CHAPTER_BOOK -> arrayOf("audio/*")
        InTabAddMenuAction.NEW_FOLDER -> emptyArray()
    }

    fun targetFolderIdForImport(activeFolderId: String?, availableFolders: List<PodcastFolder>): String? {
        val clean = activeFolderId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return clean.takeIf { id -> availableFolders.any { it.id == id } }
    }
}

