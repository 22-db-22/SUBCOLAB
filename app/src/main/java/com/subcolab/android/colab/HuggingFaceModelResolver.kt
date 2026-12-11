package com.subcolab.android.colab

import com.subcolab.android.gemini.GeminiModelRegistry
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.ColabModelRecipe
import com.subcolab.android.model.ModelAdapterType
import com.subcolab.android.model.ModelRole
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class HfFetchedMetadata(
    val repoId: String,
    val pipelineTag: String?,
    val tags: List<String>,
    val siblings: List<String>,
    val configJsonSnippet: String,
    val readmeSnippet: String,
)

/**
 * Fetches Hugging Face repository metadata (`api/models/<repo>`, `config.json`, `README.md`),
 * runs grounded Gemini resolution when a Gemini API key is configured, and ALWAYS falls back to a
 * deterministic offline heuristic analyzer so custom Hugging Face models resolve cleanly even offline.
 */
object HuggingFaceModelResolver {
    private const val TAG = "HfModelResolver"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun fetchLatestWhisperJavVersion(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/${AiModelCatalog.WHISPERJAV_GITHUB_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SUBCOLAB-Android")
            .build()
        val fetched = runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use null
                val obj = json.parseToJsonElement(body).jsonObject
                obj["tag_name"]?.jsonPrimitive?.contentOrNull
                    ?.trim()
                    ?.removePrefix("v")
                    ?.removePrefix("V")
                    ?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
        fetched ?: AiModelCatalog.DEFAULT_WHISPERJAV_VERSION
    }

    suspend fun resolveFromInput(
        rawRepoOrUrl: String,
        preferredRole: ModelRole,
        geminiApiKey: String?,
        geminiRegistry: GeminiModelRegistry? = null,
    ): Result<ColabModelRecipe> = withContext(Dispatchers.IO) {
        if (rawRepoOrUrl.trim() == "1") {
            val latestVersion = fetchLatestWhisperJavVersion()
            return@withContext Result.success(AiModelCatalog.whisperJavRecipe(latestVersion))
        }

        val repoId = AiModelCatalog.parseHuggingFaceRepoId(rawRepoOrUrl)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Enter a valid Hugging Face repo (`owner/repo`) or URL."),
            )

        if (repoId.equals(AiModelCatalog.WHISPER_JAV_ID, ignoreCase = true)) {
            val latestVersion = fetchLatestWhisperJavVersion()
            return@withContext Result.success(AiModelCatalog.whisperJavRecipe(latestVersion))
        }

        // Check if already a built-in model
        AiModelCatalog.findRecipe(repoId)?.let { builtIn ->
            return@withContext Result.success(builtIn.copy(isBuiltIn = false, isFallbackProtected = false))
        }

        val fetched = runCatching { fetchHfMetadata(repoId) }.getOrElse { err ->
            AppLogger.w(TAG, "HF API fetch failed for $repoId (${err.message}); falling back to repo-name heuristic")
            HfFetchedMetadata(
                repoId = repoId,
                pipelineTag = null,
                tags = emptyList(),
                siblings = emptyList(),
                configJsonSnippet = "",
                readmeSnippet = "",
            )
        }

        val heuristic = inferRecipeFromHfMetadata(fetched, preferredRole)

        val cleanKey = geminiApiKey?.trim()?.takeIf { it.isNotBlank() }
        if (cleanKey != null) {
            val grounded = runCatching {
                refineRecipeWithGeminiSearch(cleanKey, fetched, heuristic, geminiRegistry)
            }.onFailure { err ->
                AppLogger.w(TAG, "Gemini grounded HF model analysis skipped (${err.message})")
            }.getOrNull()
            if (grounded != null) {
                return@withContext Result.success(grounded)
            }
        }

        Result.success(heuristic)
    }

    /**
     * Pure JVM-testable heuristic parser classifying CTranslate2 Faster-Whisper, Haas-ASR,
     * HF ASR pipelines, GGUF llama.cpp, CAT-Translate, Seq2Seq MT (NLLB/Marian/Opus), and CausalLM.
     */
    fun inferRecipeFromHfMetadata(
        meta: HfFetchedMetadata,
        preferredRole: ModelRole,
    ): ColabModelRecipe {
        val repo = meta.repoId.trim()
        val lowerRepo = repo.lowercase()
        val lowerTag = meta.pipelineTag?.trim()?.lowercase().orEmpty()
        val lowerTags = meta.tags.map { it.lowercase() }
        val lowerFiles = meta.siblings.map { it.lowercase() }
        val lowerReadme = meta.readmeSnippet.lowercase()
        val lowerConfig = meta.configJsonSnippet.lowercase()
        val combined = "$lowerRepo $lowerTag ${lowerTags.joinToString(" ")} $lowerConfig"

        val ggufFiles = meta.siblings.filter { it.endsWith(".gguf", ignoreCase = true) }
        val preferredGguf = ggufFiles.firstOrNull { it.contains("q4_k_m", ignoreCase = true) }
            ?: ggufFiles.firstOrNull { it.contains("q4_k", ignoreCase = true) }
            ?: ggufFiles.firstOrNull()

        val hasCTranslateBin = lowerFiles.any { it == "model.bin" || it.endsWith("/model.bin") } &&
            (lowerRepo.contains("faster-whisper") || lowerRepo.contains("whisper") || lowerFiles.any { it.contains("vocabulary") })
        val hasNemoArchive = lowerFiles.any { it.endsWith(".nemo") }

        val isWhisperJav = lowerRepo.contains("whisperjav") || lowerRepo.contains("whisper-jav")

        val isKoreanModel = (lowerRepo.contains("qwen3_asr_1.7b_ko") ||
            lowerRepo.contains("-ko") || lowerRepo.contains("_ko") ||
            lowerRepo.contains("korean") || ("ko" in lowerTags && "multilingual" !in lowerTags && lowerTags.size <= 5))

        val isQwen3Asr = lowerRepo.contains("qwen3-asr") ||
            lowerRepo.contains("qwen3_asr") ||
            lowerConfig.contains("qwen3asr") ||
            lowerConfig.contains("qwen3_asr")

        val isHyMt = lowerRepo.contains("hy-mt") ||
            lowerRepo.contains("hy_mt") ||
            lowerRepo.contains("hymt")

        val inferredRole = when {
            isWhisperJav -> ModelRole.TRANSCRIBE
            lowerTag == "automatic-speech-recognition" -> ModelRole.TRANSCRIBE
            hasCTranslateBin || hasNemoArchive -> ModelRole.TRANSCRIBE
            isQwen3Asr || lowerRepo.contains("haas") || lowerRepo.contains("whisper") || lowerRepo.contains("asr") -> ModelRole.TRANSCRIBE
            lowerTag == "translation" -> ModelRole.TRANSLATE
            preferredGguf != null || isHyMt || lowerRepo.contains("translate") || lowerRepo.contains("opus-mt") ||
                lowerRepo.contains("nllb") || lowerRepo.contains("sugoi") || lowerRepo.contains("cat-translate") -> ModelRole.TRANSLATE
            else -> preferredRole
        }

        val isJapaneseOnly = (isWhisperJav || lowerRepo.contains("-ja-") || lowerRepo.contains("ja-en") ||
            lowerRepo.contains("haas-ja") || lowerRepo.contains("sugoi") ||
            lowerRepo.contains("cat-translate") || lowerRepo.contains("japanese") ||
            ("ja" in lowerTags && "multilingual" !in lowerTags && lowerTags.size <= 4))

        val uncensored = !(lowerRepo.contains("gemini") || lowerRepo.contains("openai") || lowerRepo.contains("gpt-"))

        val adapterType = when {
            inferredRole == ModelRole.TRANSCRIBE && isWhisperJav -> ModelAdapterType.WHISPER_JAV
            inferredRole == ModelRole.TRANSCRIBE && isQwen3Asr -> ModelAdapterType.QWEN3_ASR
            inferredRole == ModelRole.TRANSCRIBE && (lowerRepo.contains("haas") || hasNemoArchive) -> ModelAdapterType.HAAS_ASR
            inferredRole == ModelRole.TRANSCRIBE && (hasCTranslateBin || lowerRepo.contains("faster-whisper") || "ctranslate2" in lowerTags) ->
                ModelAdapterType.FASTER_WHISPER
            inferredRole == ModelRole.TRANSCRIBE -> ModelAdapterType.HF_ASR_PIPELINE
            preferredGguf != null || lowerRepo.contains("gguf") -> ModelAdapterType.LLAMA_CPP_GGUF
            isHyMt -> ModelAdapterType.HY_MT3
            lowerRepo.contains("cat-translate") -> ModelAdapterType.CAT_TRANSLATE
            lowerTag == "translation" || lowerRepo.contains("nllb") || lowerRepo.contains("opus-mt") ||
                lowerRepo.contains("marian") || lowerConfig.contains("nllb") || lowerConfig.contains("marian") ->
                ModelAdapterType.HF_SEQ2SEQ_MT
            else -> ModelAdapterType.HF_CAUSAL_MT
        }

        val isMonolingualWhisperFineTune = lowerRepo.contains("kotoba") ||
            lowerRepo.contains("reazonspeech") ||
            lowerRepo.contains("anime-whisper") ||
            lowerRepo.contains("thaki") ||
            lowerRepo.endsWith(".en") ||
            lowerRepo.contains("-ja-only") ||
            lowerRepo.contains("japanese-asr") ||
            lowerReadme.contains("transcribe only") ||
            lowerReadme.contains("does not support translation")

        val isMultilingualWhisperCapable = (
            adapterType == ModelAdapterType.WHISPER_JAV ||
                adapterType == ModelAdapterType.FASTER_WHISPER ||
                (adapterType == ModelAdapterType.HF_ASR_PIPELINE && (
                    lowerRepo.contains("whisper") ||
                        lowerConfig.contains("\"model_type\": \"whisper\"") ||
                        lowerConfig.contains("\"model_type\":\"whisper\"")
                    ))
            ) && !isMonolingualWhisperFineTune

        val isAsrOnly = inferredRole == ModelRole.TRANSCRIBE && (
            adapterType == ModelAdapterType.HAAS_ASR ||
                adapterType == ModelAdapterType.QWEN3_ASR ||
                isMonolingualWhisperFineTune ||
                (!isMultilingualWhisperCapable && (
                    adapterType == ModelAdapterType.HF_ASR_PIPELINE ||
                        isJapaneseOnly ||
                        isKoreanModel
                    ))
            )

        val preferredTranslatorId = when {
            inferredRole != ModelRole.TRANSCRIBE || !isAsrOnly -> null
            else -> AiModelCatalog.GEMINI_TEXT_TRANSLATE_ID
        }

        val langsLabel = when {
            isWhisperJav -> "Japanese → English (Noisy Audio / JAV)"
            isJapaneseOnly && inferredRole == ModelRole.TRANSLATE -> "Japanese → English"
            isJapaneseOnly -> "Japanese Only"
            isKoreanModel && inferredRole == ModelRole.TRANSLATE -> "Korean → English"
            isKoreanModel -> "Korean + Noisy TV/Dialects"
            lowerRepo.contains("nllb") -> "Multilingual (200 Languages)"
            else -> "Multilingual"
        }

        val vramNote = when (adapterType) {
            ModelAdapterType.FASTER_WHISPER -> "~2.5–3.2 GB VRAM (T4)"
            ModelAdapterType.WHISPER_JAV -> "~3.1 GB VRAM (fp16)"
            ModelAdapterType.HAAS_ASR -> "float32 ~2.5 GB VRAM (T4)"
            ModelAdapterType.QWEN3_ASR -> "float16 ~4.0 GB VRAM (T4)"
            ModelAdapterType.HF_ASR_PIPELINE -> "~2.8 GB VRAM (T4)"
            ModelAdapterType.HY_MT3 -> "~3.8 GB VRAM (fp16)"
            ModelAdapterType.LLAMA_CPP_GGUF -> if (lowerRepo.contains("14b")) "~9.5 GB VRAM (T4 offload guard)" else "~4–7 GB VRAM (GGUF)"
            ModelAdapterType.CAT_TRANSLATE -> if (lowerRepo.contains("1.4b")) "~3.2 GB VRAM (fp16)" else "~6.8 GB VRAM (fp16)"
            ModelAdapterType.HF_SEQ2SEQ_MT -> "~1.2–2.2 GB VRAM"
            ModelAdapterType.HF_CAUSAL_MT -> "~4–7 GB VRAM (fp16)"
            else -> "Colab T4 GPU"
        }

        val pipPackages = when (adapterType) {
            ModelAdapterType.FASTER_WHISPER, ModelAdapterType.WHISPER_JAV -> listOf("faster-whisper", "ctranslate2", "hf_transfer")
            ModelAdapterType.HAAS_ASR -> listOf("haas-asr @ git+https://github.com/third-intelligence/Haas-ASR.git", "hf_transfer")
            ModelAdapterType.QWEN3_ASR -> listOf("qwen-asr", "transformers", "accelerate", "hf_transfer")
            ModelAdapterType.LLAMA_CPP_GGUF -> listOf("llama-cpp-python", "huggingface_hub", "hf_transfer")
            ModelAdapterType.HF_SEQ2SEQ_MT -> listOf("transformers", "sentencepiece", "sacremoses", "hf_transfer")
            ModelAdapterType.HY_MT3 -> listOf("transformers", "accelerate", "sentencepiece", "hf_transfer")
            ModelAdapterType.HF_ASR_PIPELINE, ModelAdapterType.CAT_TRANSLATE, ModelAdapterType.HF_CAUSAL_MT ->
                listOf("transformers", "accelerate", "hf_transfer")
            else -> emptyList()
        }

        val promptTemplate = when (adapterType) {
            ModelAdapterType.CAT_TRANSLATE -> "Translate the following Japanese text into English.\n\n{source_text}"
            ModelAdapterType.HY_MT3 -> "Translate the following {source_lang} subtitle line into natural spoken English. Preserve slang, interjections, and conversational tone without commentary.\n\n{context_block}Line:\n{source_text}"
            ModelAdapterType.HF_CAUSAL_MT -> "Translate into natural English:\n\n{source_text}"
            else -> ""
        }

        val promptNotes = when (adapterType) {
            ModelAdapterType.WHISPER_JAV -> "Noise-robust Japanese ASR + built-in Whisper English translate (single-pass with Built-in, or optionally pair CAT-Translate/Sugoi)."
            ModelAdapterType.CAT_TRANSLATE -> "Plain text prompt ONLY (no chat template or system prompt)."
            ModelAdapterType.HY_MT3 -> "Context-aware TV/variety show translator (passes 1–2 prior cue lines)."
            ModelAdapterType.QWEN3_ASR -> "Qwen3-ASR speech-to-text with VAD chunking + optional forced alignment."
            ModelAdapterType.LLAMA_CPP_GGUF -> "GGUF quant ${preferredGguf ?: "*Q4_K_M*.gguf"} with T4 VRAM guard."
            ModelAdapterType.HAAS_ASR -> "Requires float32 and a separate Japanese Translator."
            else -> if (!isAsrOnly && inferredRole == ModelRole.TRANSCRIBE) {
                "Supports built-in Whisper English translate (no extra translator needed unless chosen)."
            } else if (meta.pipelineTag != null) {
                "HF pipeline: ${meta.pipelineTag}"
            } else {
                "Resolved from HF repo metadata"
            }
        }

        return ColabModelRecipe(
            id = repo,
            repoId = repo,
            displayName = repo.substringAfter('/'),
            role = inferredRole,
            adapterType = adapterType,
            uncensored = uncensored,
            languagesLabel = langsLabel,
            isJapaneseOnly = isJapaneseOnly,
            asrOnlyRequiresTranslator = isAsrOnly,
            preferredTranslatorId = preferredTranslatorId,
            speedNote = when (adapterType) {
                ModelAdapterType.WHISPER_JAV -> "JAV-Tuned Balanced VAD"
                ModelAdapterType.HAAS_ASR -> "Fast JA ASR"
                ModelAdapterType.QWEN3_ASR -> "Noisy TV / Variety ASR"
                ModelAdapterType.HY_MT3 -> "TV Dialogue MT"
                else -> "Custom HF"
            },
            vramNote = vramNote,
            ggufFilename = preferredGguf ?: if (adapterType == ModelAdapterType.LLAMA_CPP_GGUF) "*Q4_K_M*.gguf" else null,
            torchDtype = if (adapterType == ModelAdapterType.HAAS_ASR) "float32" else "float16",
            pipPackages = pipPackages,
            promptTemplate = promptTemplate,
            promptFormatNotes = promptNotes,
            sourceLangCodeDefault = when {
                isJapaneseOnly -> "jpn_Jpan"
                isKoreanModel -> "kor_Hang"
                else -> "auto"
            },
            targetLangCodeDefault = "eng_Latn",
            isBuiltIn = false,
            isFallbackProtected = false,
            hfNotes = combined.take(240),
        )
    }

    private fun fetchHfMetadata(repoId: String): HfFetchedMetadata {
        val apiReq = Request.Builder()
            .url("https://huggingface.co/api/models/$repoId")
            .header("Accept", "application/json")
            .build()
        var pipelineTag: String? = null
        val tags = mutableListOf<String>()
        val siblings = mutableListOf<String>()

        httpClient.newCall(apiReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                if (body.isNotBlank()) {
                    val obj = json.parseToJsonElement(body).jsonObject
                    pipelineTag = obj["pipeline_tag"]?.jsonPrimitive?.contentOrNull
                    obj["tags"]?.jsonArray?.forEach { el ->
                        el.jsonPrimitive.contentOrNull?.let { tags.add(it) }
                    }
                    obj["siblings"]?.jsonArray?.forEach { el ->
                        el.jsonObject["rfilename"]?.jsonPrimitive?.contentOrNull?.let { siblings.add(it) }
                    }
                }
            }
        }

        val configSnippet = fetchRawTextFile("https://huggingface.co/$repoId/raw/main/config.json", 4000)
        val readmeSnippet = fetchRawTextFile("https://huggingface.co/$repoId/raw/main/README.md", 6000)

        return HfFetchedMetadata(
            repoId = repoId,
            pipelineTag = pipelineTag,
            tags = tags,
            siblings = siblings,
            configJsonSnippet = configSnippet,
            readmeSnippet = readmeSnippet,
        )
    }

    private fun fetchRawTextFile(url: String, maxChars: Int): String {
        val req = Request.Builder().url(url).build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty().take(maxChars)
            }
        }.getOrDefault("")
    }

    private fun refineRecipeWithGeminiSearch(
        apiKey: String,
        meta: HfFetchedMetadata,
        heuristic: ColabModelRecipe,
        geminiRegistry: GeminiModelRegistry?,
    ): ColabModelRecipe? {
        val modelId = geminiRegistry
            ?.getOrderedCandidates(SubtitleQualityMode.FAST)
            ?.firstOrNull()
            ?.id
            ?: "gemini-2.5-flash"

        val prompt = """
            Analyze Hugging Face model `${meta.repoId}` for a Colab T4 (15 GB VRAM) worker.
            Pipeline tag: ${meta.pipelineTag ?: "unknown"}
            Tags: ${meta.tags.take(16).joinToString(", ")}
            Files: ${meta.siblings.take(25).joinToString(", ")}
            config.json snippet: ${meta.configJsonSnippet.take(1500)}
            README snippet: ${meta.readmeSnippet.take(2500)}

            Determine the best settings for SUBCOLAB so it runs fast with zero wasted stages:
            1) role: TRANSCRIBE or TRANSLATE
            2) adapterType: one of FASTER_WHISPER, WHISPER_JAV, HAAS_ASR, QWEN3_ASR, HF_ASR_PIPELINE, CAT_TRANSLATE, HY_MT3, LLAMA_CPP_GGUF, HF_SEQ2SEQ_MT, HF_CAUSAL_MT
            3) displayName, languagesLabel, isJapaneseOnly, uncensored
            4) asrOnlyRequiresTranslator: Set FALSE if the ASR model natively supports speech-to-English translation (e.g. multilingual Whisper, Faster-Whisper, WhisperJAV using task="translate"). Set TRUE ONLY if the model is strictly transcription-only (e.g. Haas-ASR, NeMo, Qwen3-ASR, Wav2Vec2, HuBERT, monolingual Kotoba/ReazonSpeech/Thaki fine-tunes).
            5) preferredTranslatorId: null when asrOnlyRequiresTranslator is false; otherwise `gemini-text-translate`.
            6) ggufFilename (if GGUF, prefer Q4_K_M filename), torchDtype ("float32" or "float16")
            7) pipPackages (comma separated, include hf_transfer for fast HF weights), promptTemplate (use {source_text} if CausalLM), promptFormatNotes, speedNote, vramNote
            Return strict JSON object only with keys:
            role, adapterType, displayName, languagesLabel, isJapaneseOnly, asrOnlyRequiresTranslator, preferredTranslatorId, uncensored, ggufFilename, torchDtype, pipPackages, promptTemplate, promptFormatNotes, speedNote, vramNote
        """.trimIndent()

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", prompt) })
                    })
                })
            })
            put("tools", buildJsonArray {
                add(buildJsonObject {
                    putJsonObject("google_search") {}
                })
            })
            putJsonObject("generationConfig") {
                put("temperature", 0.1)
                put("responseMimeType", "application/json")
            }
        }

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("x-goog-api-key", apiKey)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body).jsonObject
            val candidateText = root["candidates"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
                ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                ?.joinToString("\n")
                ?.trim()
                ?.removePrefix("```json")
                ?.removePrefix("```")
                ?.removeSuffix("```")
                ?.trim()
                ?: return null

            val parsed = json.parseToJsonElement(candidateText).jsonObject
            val role = runCatching {
                ModelRole.valueOf(parsed["role"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: heuristic.role.name)
            }.getOrDefault(heuristic.role)
            val adapter = runCatching {
                ModelAdapterType.valueOf(parsed["adapterType"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: heuristic.adapterType.name)
            }.getOrDefault(heuristic.adapterType)
            val pkgs = parsed["pipPackages"]?.let { el ->
                when (el) {
                    is JsonArray -> el.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                    is JsonPrimitive -> el.contentOrNull.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    else -> heuristic.pipPackages
                }
            } ?: heuristic.pipPackages

            val resolvedAsrOnly = parsed["asrOnlyRequiresTranslator"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
                ?: heuristic.asrOnlyRequiresTranslator
            val resolvedPreferredTranslator = if (!resolvedAsrOnly) {
                null
            } else {
                parsed["preferredTranslatorId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                    ?: heuristic.preferredTranslatorId
            }

            return heuristic.copy(
                displayName = parsed["displayName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: heuristic.displayName,
                role = role,
                adapterType = adapter,
                languagesLabel = parsed["languagesLabel"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: heuristic.languagesLabel,
                isJapaneseOnly = parsed["isJapaneseOnly"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: heuristic.isJapaneseOnly,
                asrOnlyRequiresTranslator = resolvedAsrOnly,
                preferredTranslatorId = resolvedPreferredTranslator,
                uncensored = parsed["uncensored"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: heuristic.uncensored,
                ggufFilename = parsed["ggufFilename"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: heuristic.ggufFilename,
                torchDtype = parsed["torchDtype"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: heuristic.torchDtype,
                pipPackages = pkgs.ifEmpty { heuristic.pipPackages },
                promptTemplate = parsed["promptTemplate"]?.jsonPrimitive?.contentOrNull ?: heuristic.promptTemplate,
                promptFormatNotes = parsed["promptFormatNotes"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: heuristic.promptFormatNotes,
                speedNote = parsed["speedNote"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: heuristic.speedNote,
                vramNote = parsed["vramNote"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: heuristic.vramNote,
            )
        }
    }
}
