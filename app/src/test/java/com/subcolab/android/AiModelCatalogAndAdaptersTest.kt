package com.subcolab.android

import com.subcolab.android.colab.HfFetchedMetadata
import com.subcolab.android.colab.HuggingFaceModelResolver
import com.subcolab.android.gemini.SubtitleEngineRouter
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.ColabModelRecipe
import com.subcolab.android.model.ModelAdapterType
import com.subcolab.android.model.ModelRole
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.SettingsCategoryId
import com.subcolab.android.model.SettingsSearchCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiModelCatalogAndAdaptersTest {

    @Test
    fun `AiModelCatalog removes deprecated models keeps built-in presets and protects deletions`() {
        val defaults = AppSettings()
        assertEquals(AiModelCatalog.DEFAULT_ASR_ID, defaults.transcribeModelId)
        assertEquals(AiModelCatalog.DEFAULT_TRANSLATE_ID, defaults.translateModelId)
        assertFalse(defaults.allowCloudFallbackForLocalModels)
        assertFalse(defaults.whisperJavUnlocked)
        assertEquals(AiModelCatalog.DEFAULT_WHISPERJAV_VERSION, defaults.whisperJavVersion)

        // Built-in transcribe list omits Haas/Qwen3/Thaki and hides WhisperJAV until unlocked
        val defaultTranscribeIds = AiModelCatalog.transcribeModels().map { it.id }
        assertTrue(AiModelCatalog.DEFAULT_ASR_ID in defaultTranscribeIds)
        assertTrue(AiModelCatalog.TURBO_ASR_ID in defaultTranscribeIds)
        assertTrue(AiModelCatalog.GEMINI_AUDIO_ASR_ID in defaultTranscribeIds)
        assertFalse(AiModelCatalog.WHISPER_JAV_ID in defaultTranscribeIds)
        assertFalse("haas-ja" in defaultTranscribeIds)
        assertFalse("qwen3-asr-ko" in defaultTranscribeIds)
        assertFalse("thaki-ko" in defaultTranscribeIds)

        // Built-in translate list keeps internal presets while UI picker hides until user adds a custom translator
        val defaultTranslateIds = AiModelCatalog.translateModels().map { it.id }
        assertEquals(
            listOf(AiModelCatalog.DEFAULT_TRANSLATE_ID, AiModelCatalog.GEMINI_TEXT_TRANSLATE_ID),
            defaultTranslateIds,
        )
        assertFalse(AiModelCatalog.hasCustomTranslateModels())

        // Faster-Whisper models carry version metadata
        val largeV3 = AiModelCatalog.findRecipe(AiModelCatalog.DEFAULT_ASR_ID)!!
        val turbo = AiModelCatalog.findRecipe(AiModelCatalog.TURBO_ASR_ID)!!
        assertTrue(largeV3.version.isNotBlank())
        assertTrue(turbo.version.isNotBlank())

        val customRecipe = ColabModelRecipe(
            id = "custom/my-translator",
            repoId = "custom/my-translator",
            displayName = "My Translator",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.HF_SEQ2SEQ_MT,
            isBuiltIn = false,
            isFallbackProtected = false,
        )
        assertTrue(AiModelCatalog.canDeleteCustomModel("custom/my-translator", listOf(customRecipe)))
        assertTrue(AiModelCatalog.hasCustomTranslateModels(listOf(customRecipe)))
        assertFalse(AiModelCatalog.canDeleteCustomModel(AiModelCatalog.DEFAULT_ASR_ID, listOf(customRecipe)))
        assertFalse(AiModelCatalog.canDeleteCustomModel(AiModelCatalog.TURBO_ASR_ID, listOf(customRecipe)))
        assertFalse(AiModelCatalog.canDeleteCustomModel(AiModelCatalog.GEMINI_TEXT_TRANSLATE_ID, listOf(customRecipe)))
    }

    @Test
    fun `SubtitleEngineRouter blocks Gemini for uncensored local models unless cloud fallback enabled`() {
        val customUncensoredPair = ColabModelRecipe(
            id = "custom/local-ja-asr",
            repoId = "custom/local-ja-asr",
            displayName = "Local JA ASR",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.HF_ASR_PIPELINE,
            asrOnlyRequiresTranslator = true,
            preferredTranslatorId = "custom/local-mt",
            uncensored = true,
        )
        val customMt = ColabModelRecipe(
            id = "custom/local-mt",
            repoId = "custom/local-mt",
            displayName = "Local MT",
            role = ModelRole.TRANSLATE,
            adapterType = ModelAdapterType.HF_SEQ2SEQ_MT,
            uncensored = true,
        )
        val customs = listOf(customUncensoredPair, customMt)

        val uncensoredLocal = AppSettings(
            processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
            transcribeModelId = customUncensoredPair.id,
            translateModelId = customMt.id,
            allowCloudFallbackForLocalModels = false,
        )
        assertFalse(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = uncensoredLocal,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
                customModels = customs,
            ),
        )

        // Enabling allowCloudFallbackForLocalModels lifts the uncensored lock
        val withCloudFallback = uncensoredLocal.copy(allowCloudFallbackForLocalModels = true)
        assertTrue(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = withCloudFallback,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
                customModels = customs,
            ),
        )

        // Hybrid: local ASR + Gemini text translate -> Colab runs ASR first (not Gemini Audio Direct)
        val hybrid = uncensoredLocal.copy(
            transcribeModelId = customUncensoredPair.id,
            translateModelId = AiModelCatalog.GEMINI_TEXT_TRANSLATE_ID,
        )
        assertFalse(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = hybrid,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
                customModels = customs,
            ),
        )

        // Gemini Audio Direct routes directly to Gemini API
        val geminiDirect = uncensoredLocal.copy(transcribeModelId = AiModelCatalog.GEMINI_AUDIO_ASR_ID)
        assertTrue(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = geminiDirect,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
                customModels = customs,
            ),
        )
    }

    @Test
    fun `HuggingFaceModelResolver parses URLs and infers adapters accurately`() {
        assertEquals(
            "kotoba-tech/kotoba-whisper-v2.0-faster",
            AiModelCatalog.parseHuggingFaceRepoId("https://huggingface.co/kotoba-tech/kotoba-whisper-v2.0-faster?tab=files"),
        )
        assertEquals(
            "sugoitoolkit/Sugoi-14B-Ultra-GGUF",
            AiModelCatalog.parseHuggingFaceRepoId("hf.co/sugoitoolkit/Sugoi-14B-Ultra-GGUF#readme"),
        )
        assertNull(AiModelCatalog.parseHuggingFaceRepoId("not_a_repo"))

        val ggufRecipe = HuggingFaceModelResolver.inferRecipeFromHfMetadata(
            meta = HfFetchedMetadata(
                repoId = "someone/anime-translator-GGUF",
                pipelineTag = "text-generation",
                tags = listOf("ja", "gguf"),
                siblings = listOf("anime-translator-Q4_K_M.gguf", "README.md"),
                configJsonSnippet = "",
                readmeSnippet = "Japanese to English uncensored anime translator",
            ),
            preferredRole = ModelRole.TRANSLATE,
        )
        assertEquals(ModelRole.TRANSLATE, ggufRecipe.role)
        assertEquals(ModelAdapterType.LLAMA_CPP_GGUF, ggufRecipe.adapterType)
        assertEquals("anime-translator-Q4_K_M.gguf", ggufRecipe.ggufFilename)
        assertTrue(ggufRecipe.uncensored)

        val whisperCt2 = HuggingFaceModelResolver.inferRecipeFromHfMetadata(
            meta = HfFetchedMetadata(
                repoId = "kotoba-tech/kotoba-whisper-v2.0-faster",
                pipelineTag = "automatic-speech-recognition",
                tags = listOf("ctranslate2", "ja"),
                siblings = listOf("model.bin", "vocabulary.json"),
                configJsonSnippet = "",
                readmeSnippet = "",
            ),
            preferredRole = ModelRole.TRANSCRIBE,
        )
        assertEquals(ModelRole.TRANSCRIBE, whisperCt2.role)
        assertEquals(ModelAdapterType.FASTER_WHISPER, whisperCt2.adapterType)

        // Settings search includes Hidden Video Vault and omits removed legacy model names
        val vaultCats = SettingsSearchCatalog.visibleCategories("vault")
        assertTrue(SettingsCategoryId.HIDDEN_VAULT in vaultCats)
        val vaultKeys = SettingsSearchCatalog.visibleItemKeysForCategory(SettingsCategoryId.HIDDEN_VAULT, "pin")
        assertTrue("show_hidden_videos" in vaultKeys)
        assertTrue("change_vault_pin" in vaultKeys)
    }

    @Test
    fun `isWhisperBeamSearchApplicable gates strictly on Faster-Whisper and non-Gemini-only engine`() {
        assertTrue(
            AiModelCatalog.isWhisperBeamSearchApplicable(
                asrModelId = AiModelCatalog.DEFAULT_ASR_ID,
                processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
            ),
        )
        assertTrue(
            AiModelCatalog.isWhisperBeamSearchApplicable(
                asrModelId = "large-v3-turbo",
                processingEngine = ProcessingEngine.COLAB_ONLY,
            ),
        )
        assertFalse(
            AiModelCatalog.isWhisperBeamSearchApplicable(
                asrModelId = AiModelCatalog.DEFAULT_ASR_ID,
                processingEngine = ProcessingEngine.GEMINI_ONLY,
            ),
        )
        assertFalse(
            AiModelCatalog.isWhisperBeamSearchApplicable(
                asrModelId = AiModelCatalog.GEMINI_AUDIO_ASR_ID,
                processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
            ),
        )

        val customHfAsr = ColabModelRecipe(
            id = "openai/whisper-large-v3-hf",
            repoId = "openai/whisper-large-v3",
            displayName = "HF Whisper",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.HF_ASR_PIPELINE,
        )
        assertFalse(
            AiModelCatalog.isWhisperBeamSearchApplicable(
                asrModelId = customHfAsr.id,
                processingEngine = ProcessingEngine.COLAB_ONLY,
                customModels = listOf(customHfAsr),
            ),
        )
    }

    @Test
    fun `WhisperJAV stays hidden until unlocked exposes version and deduplicates legacy custom recipes`() {
        // Hidden when locked (even if a legacy custom WhisperJAV entry exists)
        assertNull(AiModelCatalog.findRecipe(AiModelCatalog.WHISPER_JAV_ID, includeWhisperJav = false))
        assertEquals(
            AiModelCatalog.DEFAULT_ASR_ID,
            AiModelCatalog.normalizeAsrModelId(AiModelCatalog.WHISPER_JAV_ID, includeWhisperJav = false),
        )
        val lockedLegacy = ColabModelRecipe(
            id = "meizhong986/WhisperJAV",
            repoId = "meizhong986/WhisperJAV",
            displayName = "WhisperJAV",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.HF_ASR_PIPELINE,
        )
        assertTrue(
            AiModelCatalog.transcribeModels(listOf(lockedLegacy), includeWhisperJav = false)
                .none { it.id.equals(AiModelCatalog.WHISPER_JAV_ID, ignoreCase = true) },
        )

        // Visible with version when unlocked
        val wjav = AiModelCatalog.findRecipe(
            AiModelCatalog.WHISPER_JAV_ID,
            includeWhisperJav = true,
            whisperJavVersion = "1.10.03",
        )
        assertNotNull(wjav)
        assertEquals(ModelAdapterType.WHISPER_JAV, wjav!!.adapterType)
        assertEquals("1.10.03", wjav.version)
        assertTrue(wjav.isJapaneseOnly)
        assertFalse(wjav.asrOnlyRequiresTranslator)
        assertNull(wjav.preferredTranslatorId)
        assertEquals(
            AiModelCatalog.WHISPER_JAV_ID,
            AiModelCatalog.normalizeAsrModelId(AiModelCatalog.WHISPER_JAV_ID, includeWhisperJav = true),
        )
        assertEquals(
            AiModelCatalog.BUILT_IN_TRANSLATE_ID,
            AiModelCatalog.resolveEffectiveTranslateModelId(
                asrModelId = AiModelCatalog.WHISPER_JAV_ID,
                requestedTranslateModelId = AiModelCatalog.BUILT_IN_TRANSLATE_ID,
            ),
        )
        assertTrue(
            AiModelCatalog.isWhisperBeamSearchApplicable(
                asrModelId = AiModelCatalog.WHISPER_JAV_ID,
                processingEngine = ProcessingEngine.COLAB_ONLY,
            ),
        )

        assertEquals(
            "meizhong986/WhisperJAV",
            AiModelCatalog.parseHuggingFaceRepoId("https://github.com/meizhong986/WhisperJAV.git"),
        )

        val inferredWjav = HuggingFaceModelResolver.inferRecipeFromHfMetadata(
            meta = HfFetchedMetadata(
                repoId = "meizhong986/WhisperJAV",
                pipelineTag = null,
                tags = emptyList(),
                siblings = emptyList(),
                configJsonSnippet = "",
                readmeSnippet = "",
            ),
            preferredRole = ModelRole.TRANSCRIBE,
        )
        assertEquals(ModelAdapterType.WHISPER_JAV, inferredWjav.adapterType)
        assertEquals(ModelRole.TRANSCRIBE, inferredWjav.role)
        assertFalse(inferredWjav.asrOnlyRequiresTranslator)
        assertNull(inferredWjav.preferredTranslatorId)

        // Custom multilingual HF Whisper model auto-detects native English translation (no extra translator forced)
        val multilingualHfWhisper = HuggingFaceModelResolver.inferRecipeFromHfMetadata(
            meta = HfFetchedMetadata(
                repoId = "openai/whisper-large-v3",
                pipelineTag = "automatic-speech-recognition",
                tags = listOf("whisper", "multilingual"),
                siblings = listOf("model.safetensors", "config.json"),
                configJsonSnippet = """{"model_type":"whisper"}""",
                readmeSnippet = "Multilingual speech recognition and translation to English.",
            ),
            preferredRole = ModelRole.TRANSCRIBE,
        )
        assertEquals(ModelAdapterType.HF_ASR_PIPELINE, multilingualHfWhisper.adapterType)
        assertFalse(multilingualHfWhisper.asrOnlyRequiresTranslator)
        assertNull(multilingualHfWhisper.preferredTranslatorId)

        // Monolingual Japanese Whisper (kotoba-whisper) auto-detects ASR-only and pairs Gemini Text Translate
        val kotobaJa = HuggingFaceModelResolver.inferRecipeFromHfMetadata(
            meta = HfFetchedMetadata(
                repoId = "kotoba-tech/kotoba-whisper-v2.0-faster",
                pipelineTag = "automatic-speech-recognition",
                tags = listOf("ctranslate2", "ja"),
                siblings = listOf("model.bin", "vocabulary.json"),
                configJsonSnippet = "",
                readmeSnippet = "Japanese ASR transcribe only model.",
            ),
            preferredRole = ModelRole.TRANSCRIBE,
        )
        assertEquals(ModelAdapterType.FASTER_WHISPER, kotobaJa.adapterType)
        assertTrue(kotobaJa.asrOnlyRequiresTranslator)
        assertEquals(AiModelCatalog.GEMINI_TEXT_TRANSLATE_ID, kotobaJa.preferredTranslatorId)

        // Older saved custom entry with HF_ASR_PIPELINE is deduplicated and overridden by built-in WHISPER_JAV when unlocked
        val merged = AiModelCatalog.transcribeModels(
            customModels = listOf(lockedLegacy),
            includeWhisperJav = true,
            whisperJavVersion = "1.10.03",
        )
        assertEquals(1, merged.count { it.id.equals("meizhong986/WhisperJAV", ignoreCase = true) })
        assertEquals(
            ModelAdapterType.WHISPER_JAV,
            AiModelCatalog.findRecipe("meizhong986/WhisperJAV", listOf(lockedLegacy), includeWhisperJav = true)?.adapterType,
        )

        // Custom .nemo HuggingFace model resolves cleanly under HF_ASR_PIPELINE and requires a translator
        val nemoModel = HuggingFaceModelResolver.inferRecipeFromHfMetadata(
            meta = HfFetchedMetadata(
                repoId = "nvidia/parakeet-tdt-0.6b-v2",
                pipelineTag = "automatic-speech-recognition",
                tags = listOf("nemo"),
                siblings = listOf("parakeet-tdt-0.6b-v2.nemo", "README.md"),
                configJsonSnippet = "",
                readmeSnippet = "",
            ),
            preferredRole = ModelRole.TRANSCRIBE,
        )
        assertEquals(ModelAdapterType.HF_ASR_PIPELINE, nemoModel.adapterType)
        assertTrue(nemoModel.asrOnlyRequiresTranslator)
        assertEquals("float32", nemoModel.torchDtype)
    }

    @Test
    fun `SettingsRepository normalizeAppSettings resets deprecated models safely and honors WhisperJAV unlock`() {
        val defaultNormalized = com.subcolab.android.data.SettingsRepository.normalizeAppSettings(AppSettings())
        assertEquals(AiModelCatalog.DEFAULT_ASR_ID, defaultNormalized.transcribeModelId)
        assertEquals(AiModelCatalog.DEFAULT_TRANSLATE_ID, defaultNormalized.translateModelId)
        assertEquals("large-v3", defaultNormalized.modelId)

        val deprecatedMigrated = com.subcolab.android.data.SettingsRepository.normalizeAppSettings(
            AppSettings(
                transcribeModelId = "teamuniva/qwen3_asr_1.7b_ko",
                translateModelId = "cyberagent/cat-translate-3.3b",
                whisperJavVersion = "v1.10.03",
            ),
        )
        assertEquals(AiModelCatalog.DEFAULT_ASR_ID, deprecatedMigrated.transcribeModelId)
        assertEquals(AiModelCatalog.DEFAULT_TRANSLATE_ID, deprecatedMigrated.translateModelId)
        assertEquals("1.10.03", deprecatedMigrated.whisperJavVersion)

        val lockedWjav = com.subcolab.android.data.SettingsRepository.normalizeAppSettings(
            AppSettings(
                transcribeModelId = AiModelCatalog.WHISPER_JAV_ID,
                whisperJavUnlocked = false,
            ),
        )
        assertEquals(AiModelCatalog.DEFAULT_ASR_ID, lockedWjav.transcribeModelId)

        val unlockedWjav = com.subcolab.android.data.SettingsRepository.normalizeAppSettings(
            AppSettings(
                transcribeModelId = AiModelCatalog.WHISPER_JAV_ID,
                whisperJavUnlocked = true,
            ),
        )
        assertEquals(AiModelCatalog.WHISPER_JAV_ID, unlockedWjav.transcribeModelId)
    }
}
