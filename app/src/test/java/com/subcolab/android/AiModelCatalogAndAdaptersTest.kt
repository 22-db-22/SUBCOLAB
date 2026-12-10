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
    fun `AiModelCatalog provides expected defaults Haas auto-pairing and protected deletions`() {
        val defaults = AppSettings()
        assertEquals(AiModelCatalog.DEFAULT_ASR_ID, defaults.transcribeModelId)
        assertEquals(AiModelCatalog.DEFAULT_TRANSLATE_ID, defaults.translateModelId)
        assertFalse(defaults.allowCloudFallbackForLocalModels)

        val haas = AiModelCatalog.findRecipe(AiModelCatalog.HAAS_JA_ASR_ID)
        assertNotNull(haas)
        assertTrue(haas!!.isJapaneseOnly)
        assertTrue(haas.asrOnlyRequiresTranslator)
        assertEquals("float32", haas.torchDtype)
        assertEquals(ModelAdapterType.HAAS_ASR, haas.adapterType)

        // Haas-ja + built-in auto-pairs CAT-Translate-3.3b
        assertEquals(
            AiModelCatalog.CAT_TRANSLATE_3_3B_ID,
            AiModelCatalog.resolveEffectiveTranslateModelId(
                asrModelId = AiModelCatalog.HAAS_JA_ASR_ID,
                requestedTranslateModelId = AiModelCatalog.BUILT_IN_TRANSLATE_ID,
            ),
        )

        val cat33 = AiModelCatalog.findRecipe(AiModelCatalog.CAT_TRANSLATE_3_3B_ID)!!
        assertEquals(
            "Translate the following Japanese text into English.\n\n{source_text}",
            cat33.promptTemplate,
        )

        val sugoi = AiModelCatalog.findRecipe(AiModelCatalog.SUGOI_14B_GGUF_ID)!!
        assertEquals(ModelAdapterType.LLAMA_CPP_GGUF, sugoi.adapterType)
        assertEquals("*Q4_K_M*.gguf", sugoi.ggufFilename)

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
        assertFalse(AiModelCatalog.canDeleteCustomModel(AiModelCatalog.DEFAULT_ASR_ID, listOf(customRecipe)))
        assertFalse(AiModelCatalog.canDeleteCustomModel(AiModelCatalog.CAT_TRANSLATE_3_3B_ID, listOf(customRecipe)))
        assertFalse(AiModelCatalog.canDeleteCustomModel(AiModelCatalog.NLLB_600M_ID, listOf(customRecipe)))
    }

    @Test
    fun `SubtitleEngineRouter blocks Gemini for uncensored local models unless cloud fallback enabled`() {
        val uncensoredHaasCat = AppSettings(
            processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
            transcribeModelId = AiModelCatalog.HAAS_JA_ASR_ID,
            translateModelId = AiModelCatalog.CAT_TRANSLATE_3_3B_ID,
            allowCloudFallbackForLocalModels = false,
        )
        assertFalse(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = uncensoredHaasCat,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
            ),
        )

        // Enabling allowCloudFallbackForLocalModels lifts the uncensored lock
        val withCloudFallback = uncensoredHaasCat.copy(allowCloudFallbackForLocalModels = true)
        assertTrue(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = withCloudFallback,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
            ),
        )

        // Hybrid: Haas local ASR + Gemini text translate -> Colab runs ASR first (not Gemini Audio Direct)
        val hybrid = uncensoredHaasCat.copy(translateModelId = AiModelCatalog.GEMINI_TEXT_TRANSLATE_ID)
        assertFalse(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = hybrid,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
            ),
        )

        // Gemini Audio Direct routes directly to Gemini API
        val geminiDirect = uncensoredHaasCat.copy(transcribeModelId = AiModelCatalog.GEMINI_AUDIO_ASR_ID)
        assertTrue(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = geminiDirect,
                apiKey = "AIzaFakeKey123",
                durationSec = 120.0,
            ),
        )
    }

    @Test
    fun `HuggingFaceModelResolver parses URLs and infers adapters accurately`() {
        assertEquals(
            "third-intelligence/Haas-ja-v1.0",
            AiModelCatalog.parseHuggingFaceRepoId("https://huggingface.co/third-intelligence/Haas-ja-v1.0?tab=files"),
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

        // Settings search includes Hidden Video Vault and dual model entries cleanly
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
                asrModelId = AiModelCatalog.HAAS_JA_ASR_ID,
                processingEngine = ProcessingEngine.COLAB_ONLY,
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
    fun `WhisperJAV uses native English translation parses GitHub URLs and smart-detects model capabilities`() {
        val wjav = AiModelCatalog.findRecipe(AiModelCatalog.WHISPER_JAV_ID)
        assertNotNull(wjav)
        assertEquals(ModelAdapterType.WHISPER_JAV, wjav!!.adapterType)
        assertTrue(wjav.isJapaneseOnly)
        // WhisperJAV uses faster-whisper large-v2 which natively supports task="translate" -> English
        assertFalse(wjav.asrOnlyRequiresTranslator)
        assertNull(wjav.preferredTranslatorId)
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

        // Monolingual Japanese Whisper (kotoba-whisper) auto-detects ASR-only and pairs CAT-Translate-3.3b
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
        assertEquals(AiModelCatalog.CAT_TRANSLATE_3_3B_ID, kotobaJa.preferredTranslatorId)

        // Older saved custom entry with HF_ASR_PIPELINE should be deduplicated and overridden by built-in WHISPER_JAV
        val legacyCustomWjav = ColabModelRecipe(
            id = "meizhong986/WhisperJAV",
            repoId = "meizhong986/WhisperJAV",
            displayName = "WhisperJAV",
            role = ModelRole.TRANSCRIBE,
            adapterType = ModelAdapterType.HF_ASR_PIPELINE,
        )
        val merged = AiModelCatalog.transcribeModels(listOf(legacyCustomWjav))
        assertEquals(1, merged.count { it.id.equals("meizhong986/WhisperJAV", ignoreCase = true) })
        assertEquals(
            ModelAdapterType.WHISPER_JAV,
            AiModelCatalog.findRecipe("meizhong986/WhisperJAV", listOf(legacyCustomWjav))?.adapterType,
        )

        // Custom .nemo HuggingFace model resolves to NeMo/Haas adapter automatically and requires a translator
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
        assertEquals(ModelAdapterType.HAAS_ASR, nemoModel.adapterType)
        assertTrue(nemoModel.asrOnlyRequiresTranslator)
    }
}
