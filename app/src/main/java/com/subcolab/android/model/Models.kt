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
    HAAS_ASR("Haas-ASR (Japanese Fast ASR)"),
    QWEN3_ASR("Qwen3-ASR (Korean / Multilingual)"),
    HF_ASR_PIPELINE("HuggingFace ASR Pipeline"),
    GEMINI_AUDIO_DIRECT("Gemini API (Audio Direct)"),
    BUILT_IN_TRANSLATE("Built-in (ASR Native Translate)"),
    CAT_TRANSLATE("CAT-Translate (Japanese CausalLM)"),
    HY_MT3("Hy-MT3 (TV / Dialogue MT)"),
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
    const val HAAS_JA_ASR_ID = "third-intelligence/Haas-ja-v1.0"
    const val QWEN3_ASR_KO_ID = "TeamUNIVA/qwen3_asr_1.7b_ko"
    const val QWEN3_ASR_1_7B_ID = "Qwen/Qwen3-ASR-1.7B"
    const val THAKI_KO_DIALECTS_ID = "ThakiCloud/Thaki-ASR-KO-Dialects-v1"
    const val GEMINI_AUDIO_ASR_ID = "gemini-audio-direct"

    const val DEFAULT_TRANSLATE_ID = "built-in"
    const val BUILT_IN_TRANSLATE_ID = DEFAULT_TRANSLATE_ID
    const val CAT_TRANSLATE_3_3B_ID = "cyberagent/CAT-Translate-3.3b"
    const val CAT_TRANSLATE_1_4B_ID = "cyberagent/CAT-Translate-1.4b"
    const val HY_MT3_1_8B_ID = "tencent/Hy-MT3-1.8B"
    const val HY_MT3_7B_GGUF_ID = "tencent/Hy-MT3-7B-GGUF"
    const val SUGOI_14B_GGUF_ID = "sugoitoolkit/Sugoi-14B-Ultra-GGUF"
    const val NLLB_600M_ID = "facebook/nllb-200-distilled-600M"
    const val OPUS_JA_EN_ID = "Helsinki-NLP/opus-mt-ja-en"
    const val GEMINI_TEXT_TRANSLATE_ID = "gemini-text-translate"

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
            isBuiltIn = true,
        ),
        ColabModelRecipe(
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
            torchDtype = "float16",
            pipPackages = listOf("faster-whisper", "ctranslate2", "hf_transfer"),
            promptFormatNotes = "Noise-robust Japanese ASR + built-in Whisper English translate (single-pass with Built-in, or optionally pair CAT-Translate / Sugoi).",
            sourceLangCodeDefault = "jpn_Jpan",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = HAAS_JA_ASR_ID,
            repoId = HAAS_JA_ASR_ID,
            displayName = "Haas-ja-v1.0",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.HAAS_ASR,
            uncensored = true,
            languagesLabel = "Japanese Only",
            isJapaneseOnly = true,
            asrOnlyRequiresTranslator = true,
            preferredTranslatorId = CAT_TRANSLATE_3_3B_ID,
            speedNote = "~15x Faster",
            vramNote = "float32 ~2.5 GB VRAM",
            torchDtype = "float32",
            pipPackages = listOf("haas-asr @ git+https://github.com/third-intelligence/Haas-ASR.git"),
            promptFormatNotes = "ASR Only — requires a Japanese Translator (auto-pairs CAT-Translate-3.3b)",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = QWEN3_ASR_KO_ID,
            repoId = QWEN3_ASR_KO_ID,
            displayName = "Qwen3-ASR 1.7B Korean (Variety / Noisy TV)",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.QWEN3_ASR,
            uncensored = true,
            languagesLabel = "Korean + Noisy TV/Variety",
            asrOnlyRequiresTranslator = true,
            preferredTranslatorId = HY_MT3_1_8B_ID,
            speedNote = "Best for Noisy Korean TV",
            vramNote = "float16 ~4.0 GB VRAM",
            torchDtype = "float16",
            pipPackages = listOf("qwen-asr", "transformers", "accelerate", "hf_transfer"),
            promptFormatNotes = "ASR Only — handles overlapping variety banter & BGM; auto-pairs Hy-MT3-1.8B.",
            sourceLangCodeDefault = "kor_Hang",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = QWEN3_ASR_1_7B_ID,
            repoId = QWEN3_ASR_1_7B_ID,
            displayName = "Qwen3-ASR 1.7B Multilingual",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.QWEN3_ASR,
            uncensored = true,
            languagesLabel = "Multilingual (KR / ZH / JA / EN)",
            asrOnlyRequiresTranslator = true,
            preferredTranslatorId = HY_MT3_1_8B_ID,
            speedNote = "Best for Noisy TV/Variety",
            vramNote = "float16 ~4.0 GB VRAM",
            torchDtype = "float16",
            pipPackages = listOf("qwen-asr", "transformers", "accelerate", "hf_transfer"),
            promptFormatNotes = "ASR Only — strong noise tolerance + optional forced alignment; auto-pairs Hy-MT3-1.8B.",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = THAKI_KO_DIALECTS_ID,
            repoId = THAKI_KO_DIALECTS_ID,
            displayName = "Thaki-ASR Korean Dialects v1",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.HF_ASR_PIPELINE,
            uncensored = true,
            languagesLabel = "Korean + Regional Dialects",
            asrOnlyRequiresTranslator = true,
            preferredTranslatorId = HY_MT3_1_8B_ID,
            speedNote = "Korean Dialects / Heavy Accents",
            vramNote = "float16 ~3.1 GB VRAM",
            torchDtype = "float16",
            pipPackages = listOf("transformers", "accelerate"),
            promptFormatNotes = "ASR Only — tuned for heavy regional Korean accents; auto-pairs Hy-MT3-1.8B.",
            sourceLangCodeDefault = "kor_Hang",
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
            isBuiltIn = true,
            isFallbackProtected = true,
        ),
        ColabModelRecipe(
            id = CAT_TRANSLATE_3_3B_ID,
            repoId = CAT_TRANSLATE_3_3B_ID,
            displayName = "CAT-Translate-3.3b",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.CAT_TRANSLATE,
            uncensored = true,
            languagesLabel = "Japanese → English",
            isJapaneseOnly = true,
            speedNote = "Recommended JA Default",
            vramNote = "~6.8 GB VRAM (fp16)",
            torchDtype = "float16",
            pipPackages = listOf("transformers", "accelerate"),
            promptTemplate = "Translate the following Japanese text into English.\n\n{source_text}",
            promptFormatNotes = "Plain text prompt ONLY (no chat template or system prompt).",
            isBuiltIn = true,
            isFallbackProtected = true,
        ),
        ColabModelRecipe(
            id = CAT_TRANSLATE_1_4B_ID,
            repoId = CAT_TRANSLATE_1_4B_ID,
            displayName = "CAT-Translate-1.4b",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.CAT_TRANSLATE,
            uncensored = true,
            languagesLabel = "Japanese → English",
            isJapaneseOnly = true,
            speedNote = "Lighter & Faster",
            vramNote = "~3.2 GB VRAM (fp16)",
            torchDtype = "float16",
            pipPackages = listOf("transformers", "accelerate"),
            promptTemplate = "Translate the following Japanese text into English.\n\n{source_text}",
            promptFormatNotes = "Plain text prompt ONLY (no chat template or system prompt).",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = HY_MT3_1_8B_ID,
            repoId = HY_MT3_1_8B_ID,
            displayName = "Hy-MT3 1.8B (Korean/Asian TV MT)",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.HY_MT3,
            uncensored = true,
            languagesLabel = "Korean / Asian TV → English",
            speedNote = "Recommended Korean TV / Slang",
            vramNote = "~3.8 GB VRAM (fp16)",
            torchDtype = "float16",
            pipPackages = listOf("transformers", "accelerate", "sentencepiece"),
            promptTemplate = "Translate the following {source_lang} subtitle line into natural spoken English. Preserve slang, interjections, and conversational tone without commentary.\n\n{context_block}Line:\n{source_text}",
            promptFormatNotes = "Passes 1–2 prior cue context lines for accurate variety show & drama dialogue.",
            isBuiltIn = true,
            isFallbackProtected = true,
        ),
        ColabModelRecipe(
            id = HY_MT3_7B_GGUF_ID,
            repoId = HY_MT3_7B_GGUF_ID,
            displayName = "Hy-MT3 7B (GGUF Q4_K_M)",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.LLAMA_CPP_GGUF,
            uncensored = true,
            languagesLabel = "Korean / Asian TV → English",
            speedNote = "High-Nuance Variety / Drama",
            vramNote = "~5.2 GB VRAM (T4 offload guard)",
            ggufFilename = "*Q4_K_M*.gguf",
            pipPackages = listOf("llama-cpp-python", "huggingface_hub"),
            promptTemplate = "Translate the following {source_lang} line into natural English cleanly without commentary.\n\nSource: {source_text}\nEnglish:",
            promptFormatNotes = "Offloads ASR model if free T4 VRAM < 10.5 GB before loading GGUF.",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = SUGOI_14B_GGUF_ID,
            repoId = SUGOI_14B_GGUF_ID,
            displayName = "Sugoi-14B-Ultra (GGUF Q4_K_M)",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.LLAMA_CPP_GGUF,
            uncensored = true,
            languagesLabel = "Japanese → English",
            isJapaneseOnly = true,
            speedNote = "Anime / Slang / NSFW",
            vramNote = "~9.5 GB VRAM (T4 offload guard)",
            ggufFilename = "*Q4_K_M*.gguf",
            pipPackages = listOf("llama-cpp-python", "huggingface_hub"),
            promptFormatNotes = "Moves/unloads ASR model if free T4 VRAM < 10.5 GB before loading GGUF.",
            isBuiltIn = true,
        ),
        ColabModelRecipe(
            id = NLLB_600M_ID,
            repoId = NLLB_600M_ID,
            displayName = "NLLB-200 Distilled 600M",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.HF_SEQ2SEQ_MT,
            uncensored = true,
            languagesLabel = "200 Languages → English",
            speedNote = "Fast Multilingual",
            vramNote = "~1.8 GB VRAM",
            pipPackages = listOf("transformers", "sentencepiece"),
            sourceLangCodeDefault = "jpn_Jpan",
            targetLangCodeDefault = "eng_Latn",
            isBuiltIn = true,
            isFallbackProtected = true,
        ),
        ColabModelRecipe(
            id = OPUS_JA_EN_ID,
            repoId = OPUS_JA_EN_ID,
            displayName = "Opus-MT JA → EN",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.HF_SEQ2SEQ_MT,
            uncensored = true,
            languagesLabel = "Japanese → English",
            isJapaneseOnly = true,
            speedNote = "Ultra-Light",
            vramNote = "~0.6 GB VRAM",
            pipPackages = listOf("transformers", "sentencepiece", "sacremoses"),
            isBuiltIn = true,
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
            isBuiltIn = true,
        ),
    )

    val allBuiltInModels: List<ColabModelRecipe> = builtInTranscribeModels + builtInTranslateModels

    private val protectedIds: Set<String> = setOf(
        DEFAULT_ASR_ID.lowercase(),
        DEFAULT_TRANSLATE_ID.lowercase(),
        CAT_TRANSLATE_3_3B_ID.lowercase(),
        HY_MT3_1_8B_ID.lowercase(),
        NLLB_600M_ID.lowercase(),
    )

    fun normalizeAsrModelId(raw: String?, customModels: List<ColabModelRecipe> = emptyList()): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return DEFAULT_ASR_ID
        if (trimmed.equals(WhisperModels.DEFAULT_MODEL_ID, ignoreCase = true)) return DEFAULT_ASR_ID
        if (trimmed.equals(WhisperModels.TURBO_MODEL_ID, ignoreCase = true) ||
            trimmed.equals("turbo", ignoreCase = true)
        ) {
            return TURBO_ASR_ID
        }
        val matchBuiltIn = builtInTranscribeModels.firstOrNull {
            it.id.equals(trimmed, ignoreCase = true) || it.repoId.equals(trimmed, ignoreCase = true)
        }
        if (matchBuiltIn != null) return matchBuiltIn.id
        val matchCustom = customModels.firstOrNull {
            it.role == ModelRole.TRANSCRIBE &&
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

    fun findRecipe(modelId: String?, customModels: List<ColabModelRecipe> = emptyList()): ColabModelRecipe? {
        val raw = modelId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val mapped = when {
            raw.equals(WhisperModels.DEFAULT_MODEL_ID, ignoreCase = true) -> DEFAULT_ASR_ID
            raw.equals(WhisperModels.TURBO_MODEL_ID, ignoreCase = true) ||
                raw.equals("turbo", ignoreCase = true) -> TURBO_ASR_ID
            else -> raw
        }
        return allBuiltInModels.firstOrNull { it.id.equals(mapped, ignoreCase = true) || it.repoId.equals(mapped, ignoreCase = true) }
            ?: customModels.firstOrNull { it.id.equals(mapped, ignoreCase = true) || it.repoId.equals(mapped, ignoreCase = true) }
    }

    fun transcribeModels(customModels: List<ColabModelRecipe> = emptyList()): List<ColabModelRecipe> {
        val builtInIds = builtInTranscribeModels.flatMap { listOf(it.id.lowercase(), it.repoId.lowercase()) }.toSet()
        val extra = customModels.filter {
            it.role == ModelRole.TRANSCRIBE &&
                it.id.lowercase() !in builtInIds &&
                it.repoId.lowercase() !in builtInIds
        }
        return builtInTranscribeModels + extra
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

    fun toWorkerFasterWhisperArg(asrModelId: String): String {
        return when (normalizeAsrModelId(asrModelId)) {
            TURBO_ASR_ID -> WhisperModels.TURBO_MODEL_ID
            DEFAULT_ASR_ID -> WhisperModels.DEFAULT_MODEL_ID
            else -> asrModelId.trim().ifBlank { WhisperModels.DEFAULT_MODEL_ID }
        }
    }

    fun isFasterWhisperAdapter(asrModelId: String, customModels: List<ColabModelRecipe> = emptyList()): Boolean {
        val recipe = findRecipe(asrModelId, customModels)
        return recipe == null || recipe.adapterType == ModelAdapterType.FASTER_WHISPER
    }

    fun isWhisperBeamSearchApplicable(
        asrModelId: String,
        processingEngine: ProcessingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
        customModels: List<ColabModelRecipe> = emptyList(),
    ): Boolean {
        if (processingEngine == ProcessingEngine.GEMINI_ONLY) return false
        val recipe = findRecipe(asrModelId, customModels)
        return recipe == null ||
            recipe.adapterType == ModelAdapterType.FASTER_WHISPER ||
            recipe.adapterType == ModelAdapterType.WHISPER_JAV
    }

    fun resolveEffectiveTranslateModelId(
        asrModelId: String,
        requestedTranslateModelId: String,
        customModels: List<ColabModelRecipe> = emptyList(),
    ): String {
        val normAsr = normalizeAsrModelId(asrModelId, customModels)
        val normTrans = normalizeTranslateModelId(requestedTranslateModelId, customModels)
        val asrRecipe = findRecipe(normAsr, customModels)
        if (asrRecipe?.adapterType == ModelAdapterType.GEMINI_AUDIO_DIRECT) {
            return GEMINI_TEXT_TRANSLATE_ID
        }
        if (asrRecipe?.asrOnlyRequiresTranslator == true && normTrans == BUILT_IN_TRANSLATE_ID) {
            return asrRecipe.preferredTranslatorId
                ?: if (asrRecipe.isJapaneseOnly) CAT_TRANSLATE_3_3B_ID else NLLB_600M_ID
        }
        return normTrans
    }

    fun isGeminiAsr(asrModelId: String, customModels: List<ColabModelRecipe> = emptyList()): Boolean =
        findRecipe(asrModelId, customModels)?.adapterType == ModelAdapterType.GEMINI_AUDIO_DIRECT

    fun isGeminiTranslate(translateModelId: String, customModels: List<ColabModelRecipe> = emptyList()): Boolean =
        findRecipe(translateModelId, customModels)?.adapterType == ModelAdapterType.GEMINI_TEXT_TRANSLATE

    fun isUncensoredLocalPair(
        asrModelId: String,
        translateModelId: String,
        customModels: List<ColabModelRecipe> = emptyList(),
    ): Boolean {
        val asr = findRecipe(normalizeAsrModelId(asrModelId, customModels), customModels) ?: return false
        if (asr.adapterType == ModelAdapterType.GEMINI_AUDIO_DIRECT || !asr.uncensored) return false
        val effTransId = resolveEffectiveTranslateModelId(asr.id, translateModelId, customModels)
        val trans = findRecipe(effTransId, customModels) ?: return false
        return trans.adapterType != ModelAdapterType.GEMINI_TEXT_TRANSLATE && trans.uncensored
    }

    fun canDeleteCustomModel(modelId: String, customModels: List<ColabModelRecipe>): Boolean {
        val trimmed = modelId.trim().lowercase()
        if (trimmed in protectedIds) return false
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
)

@Serializable
data class AudioMetadataOverride(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val year: String? = null,
)

@Serializable
data class LibraryPrefsState(
    val podcastKeys: Set<String> = emptySet(),
    val hiddenAudioKeys: Set<String> = emptySet(),
    val podcastResume: Map<String, PodcastResumeState> = emptyMap(),
    val dismissedBannerIds: Set<String> = emptySet(),
    val metadataOverrides: Map<String, AudioMetadataOverride> = emptyMap(),
)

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
    fun effectiveTranscribeModelId(customModels: List<ColabModelRecipe> = emptyList()): String {
        val candidate = transcribeModelId.takeIf { it.isNotBlank() } ?: modelId
        return AiModelCatalog.normalizeAsrModelId(candidate, customModels)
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
data class PreviousJobCache(
    val rawUrl: String,
    val normalizedUrl: String,
    val sourceLang: String,
    val mode: WorkflowMode = WorkflowMode.DOWNLOAD_AND_TRANSLATE,
    val titleSlug: String,
    val subtitlesCompleted: Boolean = false,
    val savedMp4Uri: String? = null,
    val savedMp4Path: String? = null,
    val savedSrtPath: String? = null,
    val localVideoUri: String? = null,
    val resumeFromSec: Double = 0.0,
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
                !internalEnSrtPath.isNullOrBlank() ||
                !origSrtDisplayPath.isNullOrBlank() ||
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
    val matchKeys: Set<String> = emptySet(),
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
    ALL_SONGS("All Songs"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
    PODCASTS("Podcasts"),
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
    val previousJob: PreviousJobCache? = null,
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
    val previousJob: PreviousJobCache? = null,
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
            previousJob?.resumeFromSec ?: 0.0,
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
