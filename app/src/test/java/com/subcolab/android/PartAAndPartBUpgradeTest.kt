package com.subcolab.android

import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.gemini.GeminiClient
import com.subcolab.android.gemini.GeminiModelRegistry
import com.subcolab.android.gemini.SubtitleEngineRouter
import com.subcolab.android.media.StreamExtractor
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.GeminiCooldownReason
import com.subcolab.android.model.GeminiModelCooldown
import com.subcolab.android.model.GeminiModelInfo
import com.subcolab.android.model.GeminiModelTier
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.SettingsCategoryId
import com.subcolab.android.model.SettingsSearchCatalog
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.model.ThemeMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartAAndPartBUpgradeTest {

    @Test
    fun `GeminiModelRegistry filters non-multimodal models and sorts by version then GA then token limit`() {
        val rawCatalogJson = """
            {
              "models": [
                {
                  "name": "models/text-embedding-004",
                  "displayName": "Embedding 004",
                  "supportedGenerationMethods": ["embedContent"]
                },
                {
                  "name": "models/gemini-2.5-flash-preview-04-17",
                  "displayName": "Gemini 2.5 Flash Preview",
                  "outputTokenLimit": 65536,
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash",
                  "displayName": "Gemini 2.5 Flash",
                  "outputTokenLimit": 32768,
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash-lite",
                  "displayName": "Gemini 2.5 Flash-Lite",
                  "outputTokenLimit": 65536,
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-3.0-pro",
                  "displayName": "Gemini 3.0 Pro",
                  "outputTokenLimit": 65536,
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash-tts",
                  "displayName": "Gemini TTS",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-live-2.5-flash",
                  "displayName": "Gemini Live",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemma-3-27b-it",
                  "displayName": "Gemma 3",
                  "supportedGenerationMethods": ["generateContent"]
                }
              ],
              "nextPageToken": "page2"
            }
        """.trimIndent()

        val (models, nextPage) = GeminiModelRegistry.parseModelsJsonCatalog(rawCatalogJson)
        assertEquals("page2", nextPage)
        assertEquals(
            listOf(
                "gemini-3.0-pro",
                "gemini-2.5-flash-lite",
                "gemini-2.5-flash",
                "gemini-2.5-flash-preview-04-17",
            ),
            models.map { it.id },
        )
        assertEquals(GeminiModelTier.NORMAL, models[0].tier)
        assertEquals(GeminiModelTier.FLASH_LITE, models[1].tier)
        assertEquals(GeminiModelTier.FLASH, models[2].tier)
    }

    @Test
    fun `GeminiModelRegistry buildOrderedCandidates honors Fast vs Quality priority and cooldown expiry`() {
        val catalog = listOf(
            GeminiModelRegistry.parseModelInfo("gemini-3.5-flash-lite", outputTokenLimit = 65536),
            GeminiModelRegistry.parseModelInfo("gemini-3.6-flash", outputTokenLimit = 65536),
            GeminiModelRegistry.parseModelInfo("gemini-4-pro", outputTokenLimit = 65536),
        )
        val now = 1_000_000L
        val cooldowns = mapOf(
            "gemini-3.5-flash-lite" to GeminiModelCooldown(
                reason = GeminiCooldownReason.RATE_LIMITED,
                expiresAtMs = now + 30_000L,
            ),
            "gemini-3.6-flash" to GeminiModelCooldown(
                reason = GeminiCooldownReason.RATE_LIMITED,
                expiresAtMs = now - 1_000L, // expired!
            ),
        )

        val fast = GeminiModelRegistry.buildOrderedCandidates(
            catalog = catalog,
            cooldowns = cooldowns,
            qualityMode = SubtitleQualityMode.FAST,
            nowMs = now,
        )
        assertEquals(listOf("gemini-3.6-flash", "gemini-4-pro"), fast.map { it.id })

        val quality = GeminiModelRegistry.buildOrderedCandidates(
            catalog = catalog,
            cooldowns = emptyMap(),
            qualityMode = SubtitleQualityMode.QUALITY,
            nowMs = now,
        )
        assertEquals(listOf("gemini-4-pro", "gemini-3.6-flash", "gemini-3.5-flash-lite"), quality.map { it.id })

        val seedsFast = GeminiModelRegistry.buildOrderedCandidates(
            catalog = emptyList(),
            cooldowns = emptyMap(),
            qualityMode = SubtitleQualityMode.FAST,
            nowMs = now,
        )
        assertTrue(seedsFast.first().tier == GeminiModelTier.FLASH_LITE)
    }

    @Test
    fun `GeminiModelRegistry parseRetryCooldownMs differentiates billing vs rate-limit`() {
        val paid = GeminiModelRegistry.parseRetryCooldownMs(
            httpCode = 400,
            errorBody = "Free tier billing not enabled for this model",
            retryAfterHeader = null,
        )
        assertNotNull(paid)
        assertEquals(GeminiCooldownReason.PAID_OR_UNAVAILABLE, paid!!.first)
        assertEquals(GeminiModelRegistry.PAID_COOLDOWN_MS, paid.second)

        val rateLimited = GeminiModelRegistry.parseRetryCooldownMs(
            httpCode = 429,
            errorBody = "RESOURCE_EXHAUSTED retry in 42s",
            retryAfterHeader = null,
        )
        assertNotNull(rateLimited)
        assertEquals(GeminiCooldownReason.RATE_LIMITED, rateLimited!!.first)
        assertEquals(42_000L, rateLimited.second)
    }

    @Test
    fun `GeminiClient parses fenced video cues with chunk offset and rejects malformed batches`() {
        val fenced = """
            ```json
            {
              "cues": [
                {"start_ms": 1500, "end_ms": 4200, "text": "Hello everyone."},
                {"start_ms": 500, "end_ms": 1200, "text": "Wait!"}
              ]
            }
            ```
        """.trimIndent()
        val cues = GeminiClient.parseAndValidateVideoCues(fenced, offsetMs = 150_000L)
        assertEquals(2, cues.size)
        assertEquals(150_500L, cues[0].startMs)
        assertEquals("Wait!", cues[0].text)
        assertEquals(151_500L, cues[1].startMs)
        assertEquals(154_200L, cues[1].endMs)

        val badBatch = """
            {
              "cues": [
                {"start_ms": 1000, "end_ms": 500, "text": "Broken end <= start"},
                {"start_ms": -10, "end_ms": 500, "text": "Negative start"},
                {"start_ms": 2000, "end_ms": 3000, "text": ""},
                {"start_ms": 4000, "end_ms": 5000, "text": "Only one ok"}
              ]
            }
        """.trimIndent()
        assertTrue(GeminiClient.parseAndValidateVideoCues(badBatch).isEmpty())
    }

    @Test
    fun `GeminiClient parses 3-line music cues preserving UTF-8 scripts`() {
        val raw = """
            {
              "cues": [
                {
                  "start_ms": 12000,
                  "end_ms": 16500,
                  "original": "보고 싶다",
                  "english": "I miss you",
                  "transliteration": "bo-go sip-da"
                },
                {
                  "start_ms": 17000,
                  "end_ms": 21000,
                  "original": "तुम ही हो",
                  "english": "You are the only one",
                  "transliteration": "tum hi ho"
                }
              ]
            }
        """.trimIndent()
        val cues = GeminiClient.parseAndValidateMusicCues(raw)
        assertEquals(2, cues.size)
        assertEquals("보고 싶다", cues[0].original)
        assertEquals("I miss you", cues[0].english)
        assertEquals("bo-go sip-da", cues[0].transliteration)
        assertEquals("तुम ही हो", cues[1].original)
    }

    @Test
    fun `StreamExtractor parseYtDlpTransferProgress parses percent speed ETA and playlist index`() {
        val p1 = StreamExtractor.parseYtDlpTransferProgress(
            progress = 42.5f,
            etaInSeconds = 18L,
            line = "[download]  42.5% of   24.80MiB at    1.85MiB/s ETA 00:18",
        )
        assertEquals(42, p1.percent)
        assertEquals("1.85MiB/s", p1.speedText)
        assertEquals("00:18", p1.etaText)
        assertEquals(0, p1.itemTotal)

        val p2 = StreamExtractor.parseYtDlpTransferProgress(
            progress = -1f,
            etaInSeconds = 95L,
            line = "[download] Downloading item 3 of 12 (75.0%)",
        )
        assertEquals(75, p2.percent)
        assertEquals(3, p2.itemIndex)
        assertEquals(12, p2.itemTotal)
        assertEquals("01:35", p2.etaText)
    }

    @Test
    fun `AppPrivateStateStore validates podcast resume thresholds and track match keys`() {
        // Under 2 seconds played -> do not resume
        assertEquals(0L, AppPrivateStateStore.resolveValidResumePositionMs(1_500L, 600_000L))
        // Mid playback -> preserve position
        assertEquals(185_000L, AppPrivateStateStore.resolveValidResumePositionMs(185_000L, 600_000L))
        // Under 10 seconds left -> clear resume
        assertEquals(0L, AppPrivateStateStore.resolveValidResumePositionMs(592_000L, 600_000L))
        // Over 98% complete -> clear resume
        assertEquals(0L, AppPrivateStateStore.resolveValidResumePositionMs(590_000L, 600_000L))

        val keys = AppPrivateStateStore.buildTrackMatchKeys(
            trackId = "track_1",
            uriString = "file:///storage/Music/Episode_01.mp3",
            filePath = "/storage/Music/Episode_01.mp3",
            title = "Episode 01",
            durationMs = 1_800_000L,
            packId = "pack_1",
            fileSizeBytes = 12_345_678L,
        )
        assertTrue("id:track_1" in keys)
        assertTrue("pack:pack_1" in keys)
        assertTrue("uri:file:///storage/Music/Episode_01.mp3" in keys)
        assertTrue("canon:episode_01.mp3|12345678" in keys)
        assertTrue("stemdur:episode01|1800" in keys)
    }

    @Test
    fun `Podcasts are strictly excluded from music tabs`() {
        val song = AudioTrackItem(
            id = "s1",
            title = "Night Song",
            uriString = "file:///music/song.opus",
            isPodcast = false,
        )
        val podcast = AudioTrackItem(
            id = "p1",
            title = "Tech Talk Ep 4",
            uriString = "file:///music/podcast.mp3",
            isPodcast = true,
            resumePositionMs = 125_000L,
        )
        val all = listOf(song, podcast)
        val musicOnly = all.filter { !it.isPodcast }
        val podcastsOnly = all.filter { it.isPodcast }

        assertEquals(listOf("s1"), musicOnly.map { it.id })
        assertEquals(listOf("p1"), podcastsOnly.map { it.id })
        assertEquals(
            listOf(
                AudioBrowseMode.RECENT,
                AudioBrowseMode.ALL_SONGS,
                AudioBrowseMode.FOLDERS,
                AudioBrowseMode.PLAYLISTS,
                AudioBrowseMode.ARTISTS,
            ),
            AudioBrowseMode.entries,
        )
    }

    @Test
    fun `AppSettings preserves legacy defaults even when deserializing older JSON`() {
        val defaults = AppSettings()
        assertEquals("auto", defaults.defaultSourceLang)
        assertTrue(defaults.autoOpenPlayerOnReady)
        assertEquals(720, defaults.defaultVideoMaxHeight)
        assertFalse(defaults.defaultVocalBoost)
        assertFalse(defaults.defaultHighPrecisionBeam)
        assertFalse(defaults.defaultIncludeOriginalSubs)
        assertEquals(10, defaults.playerSeekStepSec)
        assertTrue(defaults.floatingMusicBarEnabled)
        assertTrue(defaults.podcastAutoResumeEnabled)
        assertEquals(ThemeMode.SYSTEM, defaults.themeMode)
        assertEquals(10, defaults.preferColabThresholdMin)
        assertEquals(10, defaults.resolvedPreferColabThresholdMin)
        assertEquals(1, AppSettings(preferColabThresholdMin = 0).resolvedPreferColabThresholdMin)
        assertEquals(1440, AppSettings(preferColabThresholdMin = 3000).resolvedPreferColabThresholdMin)

        val legacyJson = """
            {
              "cleanAudio": true,
              "subtitleFontSize": 50
            }
        """.trimIndent()
        val parser = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
        val decoded = parser.decodeFromString<AppSettings>(legacyJson)
        assertTrue(decoded.cleanAudio)
        assertEquals(50, decoded.subtitleFontSize)
        assertEquals("auto", decoded.defaultSourceLang)
        assertTrue(decoded.autoOpenPlayerOnReady)
        assertEquals(720, decoded.defaultVideoMaxHeight)
        assertEquals(10, decoded.playerSeekStepSec)
        assertEquals(10, decoded.preferColabThresholdMin)
        assertTrue(decoded.floatingMusicBarEnabled)
        assertTrue(decoded.podcastAutoResumeEnabled)
    }

    @Test
    fun `SubtitleEngineRouter honors customizable preferColabThresholdMin`() {
        val shortThreshold = AppSettings(
            processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
            preferColabOver10Min = true,
            preferColabThresholdMin = 3,
        )
        assertTrue(SubtitleEngineRouter.shouldUseGeminiForSettings(shortThreshold, "AIzaTestKey", durationSec = 120.0))
        assertFalse(SubtitleEngineRouter.shouldUseGeminiForSettings(shortThreshold, "AIzaTestKey", durationSec = 240.0))

        val longThreshold = shortThreshold.copy(preferColabThresholdMin = 25)
        assertTrue(SubtitleEngineRouter.shouldUseGeminiForSettings(longThreshold, "AIzaTestKey", durationSec = 900.0))
        assertFalse(SubtitleEngineRouter.shouldUseGeminiForSettings(longThreshold, "AIzaTestKey", durationSec = 1600.0))

        val geminiOnly = shortThreshold.copy(processingEngine = ProcessingEngine.GEMINI_ONLY)
        assertTrue(SubtitleEngineRouter.shouldUseGeminiForSettings(geminiOnly, "AIzaTestKey", durationSec = 3600.0))
    }

    @Test
    fun `SettingsSearchCatalog filters categories and individual items accurately`() {
        assertEquals(SettingsCategoryId.entries, SettingsSearchCatalog.visibleCategories(""))

        val displayCats = SettingsSearchCatalog.visibleCategories("display")
        assertTrue(SettingsCategoryId.DISPLAY_AND_SUBTITLES in displayCats)
        val displayAllKeys = SettingsSearchCatalog.visibleItemKeysForCategory(SettingsCategoryId.DISPLAY_AND_SUBTITLES, "display")
        assertTrue("app_theme" in displayAllKeys)
        assertTrue("player_seek_step" in displayAllKeys)

        val beamCats = SettingsSearchCatalog.visibleCategories("beam")
        assertEquals(listOf(SettingsCategoryId.VIDEO_AND_TRANSLATION), beamCats)
        assertEquals(
            setOf("high_precision_beam"),
            SettingsSearchCatalog.visibleItemKeysForCategory(SettingsCategoryId.VIDEO_AND_TRANSLATION, "beam"),
        )

        val opacityCats = SettingsSearchCatalog.visibleCategories("floating opacity")
        assertEquals(listOf(SettingsCategoryId.DISPLAY_AND_SUBTITLES), opacityCats)
        assertEquals(
            setOf("floating_bar_opacity"),
            SettingsSearchCatalog.visibleItemKeysForCategory(SettingsCategoryId.DISPLAY_AND_SUBTITLES, "floating opacity"),
        )

        assertTrue(SettingsSearchCatalog.visibleCategories("nonexistent_xyz_setting").isEmpty())
    }
}
