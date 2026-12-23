package com.subcolab.android.model

enum class SettingsCategoryId(
    val title: String,
    val keywords: String,
) {
    GENERAL(
        title = "General Settings",
        keywords = "general defaults language auto open watch now player quick tips banners",
    ),
    API_AND_ENGINE(
        title = "API Key & AI Engine",
        keywords = "api key gemini studio colab whisper engine oauth tunnel t4 gpu models",
    ),
    DISPLAY_AND_SUBTITLES(
        title = "Display & Subtitles",
        keywords = "display appearance theme dark light subtitle font border box delay seek step floating bar overlay opacity",
    ),
    VIDEO_AND_TRANSLATION(
        title = "Video & Translation",
        keywords = "video resolution 480p 720p 1080p mp4 clean audio vocal boost beam search original subtitles cookies youtube",
    ),
    DOWNLOADS(
        title = "Downloads",
        keywords = "downloads turbo multi stream aria2c parallel connections 4 6 8 auto resume error recovery retry",
    ),
    AUDIO_AND_LIBRARY(
        title = "Audio & Podcast Library",
        keywords = "audio music opus m4a mp3 quality folders saf rescan podcast resume position hidden tracks",
    ),
    HIDDEN_VAULT(
        title = "Hidden Video Vault",
        keywords = "hidden video vault pin lock unlock private hide unhide restore",
    ),
    LOGS_AND_DIAGNOSTICS(
        title = "Logs & Troubleshooting",
        keywords = "logs crash bug debug error report copy view",
    ),
    ABOUT(
        title = "About SUBCOLAB",
        keywords = "about version github creator 22-db-22 credits openscribe whisper libmpv licenses",
    ),
}

data class SettingsSearchItem(
    val key: String,
    val category: SettingsCategoryId,
    val title: String,
    val keywords: String,
)

object SettingsSearchCatalog {

    val items: List<SettingsSearchItem> = listOf(
        // General Settings
        SettingsSearchItem("default_language", SettingsCategoryId.GENERAL, "Default Spoken Source Language", "language source spoken auto detect korean japanese chinese hindi default"),
        SettingsSearchItem("auto_open_player", SettingsCategoryId.GENERAL, "Auto-Open Player When Ready", "auto open player watch now launch ready"),
        SettingsSearchItem("restore_tips", SettingsCategoryId.GENERAL, "Restore Quick Tips & Banners", "restore quick tips dismissed banners reset help"),

        // API Key & AI Engine
        SettingsSearchItem("gemini_api_key", SettingsCategoryId.API_AND_ENGINE, "Google AI Studio Gemini API Key", "api key gemini studio encrypted privacy token"),
        SettingsSearchItem("processing_engine", SettingsCategoryId.API_AND_ENGINE, "Processing Engine", "processing engine auto gemini colab fallback router"),
        SettingsSearchItem("quality_mode", SettingsCategoryId.API_AND_ENGINE, "Subtitle & Lyrics Quality Mode", "subtitle lyrics quality mode fast balanced flash lite pro"),
        SettingsSearchItem("prefer_colab_10min", SettingsCategoryId.API_AND_ENGINE, "Prefer Colab for Long Videos (Custom Minutes)", "prefer colab 10 minutes threshold custom duration long video"),
        SettingsSearchItem("race_colab_warm", SettingsCategoryId.API_AND_ENGINE, "Race When Colab Warm", "race warm experimental parallel t4 gpu"),
        SettingsSearchItem("gemini_catalog", SettingsCategoryId.API_AND_ENGINE, "Gemini Weekly Model Catalog", "gemini model catalog weekly auto sync refresh cooldown"),
        SettingsSearchItem("transcribe_model", SettingsCategoryId.API_AND_ENGINE, "Transcribe (ASR) Model", "whisper transcribe asr model faster-whisper large-v3 large v3 turbo gemini audio uncensored t4 gpu"),
        SettingsSearchItem("uncensored_routing", SettingsCategoryId.API_AND_ENGINE, "Uncensored Local & Cloud Fallback", "uncensored strict local cloud fallback gemini route"),
        SettingsSearchItem("add_custom_hf_model", SettingsCategoryId.API_AND_ENGINE, "Custom Models, Cache & Updates", "huggingface hf github custom model add url repo gguf pipeline clear cache remove loaded update runtime packages"),
        SettingsSearchItem("colab_account", SettingsCategoryId.API_AND_ENGINE, "Google Colab Account", "colab google account sign in sign out oauth client loopback"),
        SettingsSearchItem("custom_tunnel", SettingsCategoryId.API_AND_ENGINE, "Custom Colab Tunnel URL", "custom tunnel url trycloudflare bearer token sse"),

        // Display & Subtitles
        SettingsSearchItem("app_theme", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "App Theme", "appearance theme mode system soft dark light"),
        SettingsSearchItem("ui_style", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "UI Style", "ui style theme engine current industrial cyberpunk mecha cassette liquid glass minimal oled"),
        SettingsSearchItem("subtitle_font_size", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Subtitle Font Size", "subtitle font size px caption text"),
        SettingsSearchItem("subtitle_border", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Subtitle Outline Width", "subtitle border outline stroke thickness"),
        SettingsSearchItem("subtitle_box", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Subtitle Dark Background Box", "subtitle box background dark box"),
        SettingsSearchItem("subtitle_delay", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Default Subtitle Timing Delay", "subtitle timing delay offset sync seconds"),
        SettingsSearchItem("player_seek_step", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Double-Tap Player Seek Step", "player double tap seek step rewind forward 5s 10s 15s 30s"),
        SettingsSearchItem("floating_bar_enabled", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Show Floating Music Bar Over Apps", "floating music bar enable show over apps home background"),
        SettingsSearchItem("floating_bar_opacity", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Floating Music Bar Opacity", "floating bar opacity transparency alpha"),
        SettingsSearchItem("overlay_permission", SettingsCategoryId.DISPLAY_AND_SUBTITLES, "Overlay Permission", "display over other apps overlay permission"),

        // Video & Translation
        SettingsSearchItem("default_video_res", SettingsCategoryId.VIDEO_AND_TRANSLATION, "Default Video Resolution", "video resolution quality 480p 720p 1080p hd mp4 download"),
        SettingsSearchItem("clean_audio", SettingsCategoryId.VIDEO_AND_TRANSLATION, "Clean Noisy Audio", "clean noisy audio afftdn loudnorm denoise colab gemini"),
        SettingsSearchItem("vocal_boost", SettingsCategoryId.VIDEO_AND_TRANSLATION, "Default Vocal Boost / Cut Music", "vocal boost cut music speech isolate song colab gemini"),
        SettingsSearchItem("high_precision_beam", SettingsCategoryId.VIDEO_AND_TRANSLATION, "Default High-Precision Beam Search (Whisper models only)", "high precision beam search 8 accuracy default whisper"),
        SettingsSearchItem("include_orig_subs", SettingsCategoryId.VIDEO_AND_TRANSLATION, "Always Include Original-Language Subtitles", "original language subtitles dual track default"),
        SettingsSearchItem("youtube_cookies", SettingsCategoryId.VIDEO_AND_TRANSLATION, "YouTube cookies.txt", "youtube cookies.txt import remove age restricted"),

        // Downloads
        SettingsSearchItem("turbo_multi_stream", SettingsCategoryId.DOWNLOADS, "Turbo Multi-Stream (Non-YouTube)", "turbo multi stream aria2c parallel fast downloads non youtube"),
        SettingsSearchItem("non_youtube_stream_count", SettingsCategoryId.DOWNLOADS, "Non-YouTube Stream Count", "stream count parallel connections 4 6 8 aria2c"),
        SettingsSearchItem("auto_resume_recovery", SettingsCategoryId.DOWNLOADS, "Auto-Resume & Error Recovery", "auto resume error recovery retry part network drop"),

        // Audio & Podcast Library
        SettingsSearchItem("audio_quality", SettingsCategoryId.AUDIO_AND_LIBRARY, "Audio Download Quality", "audio download quality opus m4a aac mp3 bitrate"),
        SettingsSearchItem("audio_folders", SettingsCategoryId.AUDIO_AND_LIBRARY, "Audio Library Folders", "audio library folders music subcolab add folder rescan"),
        SettingsSearchItem("podcast_resume", SettingsCategoryId.AUDIO_AND_LIBRARY, "Remember Podcast Playback Position", "podcast remember resume playback position progress"),
        SettingsSearchItem("unhide_tracks", SettingsCategoryId.AUDIO_AND_LIBRARY, "Restore Hidden Audio Tracks", "restore unhide hidden audio songs tracks"),
        SettingsSearchItem("layout_backup", SettingsCategoryId.AUDIO_AND_LIBRARY, "Export / Import Layout (.json)", "export import backup restore layout json folders podcast resume upload date"),

        // Hidden Video Vault
        SettingsSearchItem("show_hidden_videos", SettingsCategoryId.HIDDEN_VAULT, "Show Hidden Videos", "show hidden videos vault unlock lock pin"),
        SettingsSearchItem("change_vault_pin", SettingsCategoryId.HIDDEN_VAULT, "Set / Change Hidden Vault PIN", "set change hidden vault pin password reset"),
        SettingsSearchItem("vault_warning", SettingsCategoryId.HIDDEN_VAULT, "Vault Private Storage Notice", "vault uninstall notice warning private filesdir unhide"),

        // Logs & Troubleshooting
        SettingsSearchItem("crash_and_logs", SettingsCategoryId.LOGS_AND_DIAGNOSTICS, "Last Crash / Debug Logs", "last crash debug logs view copy report"),

        // About SUBCOLAB
        SettingsSearchItem("about_info", SettingsCategoryId.ABOUT, "About SUBCOLAB & Licenses", "about subcolab v2.0 creator 22-db-22 github credits licenses"),
    )

    private fun tokenize(query: String): List<String> =
        query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

    private fun matchesAllTokens(haystack: String, tokens: List<String>): Boolean {
        if (tokens.isEmpty()) return true
        val lower = haystack.lowercase()
        return tokens.all { lower.contains(it) }
    }

    fun visibleCategories(query: String): List<SettingsCategoryId> {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return SettingsCategoryId.entries
        return SettingsCategoryId.entries.filter { shouldIncludeCategory(it, query) }
    }

    fun shouldIncludeCategory(category: SettingsCategoryId, query: String): Boolean {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return true
        if (matchesAllTokens("${category.title} ${category.keywords}", tokens)) return true
        return items.any { it.category == category && matchesAllTokens("${it.title} ${it.keywords}", tokens) }
    }

    fun visibleItemKeysForCategory(category: SettingsCategoryId, query: String): Set<String> {
        val categoryItems = items.filter { it.category == category }
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return categoryItems.map { it.key }.toSet()
        if (matchesAllTokens(category.title, tokens)) {
            return categoryItems.map { it.key }.toSet()
        }
        val matchedItems = categoryItems.filter { matchesAllTokens("${it.title} ${it.keywords}", tokens) }
        return if (matchedItems.isNotEmpty()) {
            matchedItems.map { it.key }.toSet()
        } else if (matchesAllTokens(category.keywords, tokens)) {
            categoryItems.map { it.key }.toSet()
        } else {
            emptySet()
        }
    }
}
