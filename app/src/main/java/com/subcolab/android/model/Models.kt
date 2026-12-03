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
    val index: Int,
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
        return if (trimmed.equals(TURBO_MODEL_ID, ignoreCase = true) || trimmed.equals("turbo", ignoreCase = true)) {
            TURBO_MODEL_ID
        } else {
            DEFAULT_MODEL_ID
        }
    }
}

@Serializable
data class SubtitleRetranslateOptions(
    val sourceLang: String = "auto",
    val cleanAudio: Boolean = false,
    val vocalBoost: Boolean = false,
    val includeOriginal: Boolean = false,
    val modelId: String = WhisperModels.DEFAULT_MODEL_ID,
    val beamSize: Int = 5,
    val initialPrompt: String = "",
)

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
    val enqueuedAtMs: Long = System.currentTimeMillis(),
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
) {
    val effectiveId: String
        get() = id.ifBlank { "${folderName.ifBlank { titleSlug }}_$createdAtMs" }

    val effectiveFolder: String
        get() = folderName.ifBlank { titleSlug.take(42).trim('_').ifBlank { "SUBCOLAB_Video" } }

    val displayName: String
        get() = titleSlug.replace('_', ' ').trim().ifBlank { effectiveFolder.replace('_', ' ') }

    val hasVideo: Boolean
        get() = !mp4UriString.isNullOrBlank() || !internalVideoPath.isNullOrBlank() || isLocalVideo

    val hasAudioTrack: Boolean
        get() = !audioUriString.isNullOrBlank() || !internalAudioPath.isNullOrBlank()

    val hasSubtitles: Boolean
        get() = (cueCount > 0 || origCueCount > 0) && (
            !srtDisplayPath.isNullOrBlank() ||
                !internalEnSrtPath.isNullOrBlank() ||
                !origSrtDisplayPath.isNullOrBlank() ||
                !internalOrigSrtPath.isNullOrBlank()
            )

    val effectiveLyricsPath: String?
        get() = internalLyricsPath?.takeIf { it.isNotBlank() }
            ?: internalEnSrtPath?.takeIf { it.isNotBlank() }
            ?: internalOrigSrtPath?.takeIf { it.isNotBlank() }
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
) {
    val hasLyrics: Boolean
        get() = !lyricsPath.isNullOrBlank()
}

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
    val notFoundOnline: Boolean = false,
    val sourceLabel: String? = null,
    val errorMessage: String? = null,
    val whisperStatusText: String? = null,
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
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val lyrics: List<LyricsLine> = emptyList(),
    val statusNotice: String? = null,
) {
    val isActiveSession: Boolean
        get() = currentTrack != null && (isPlaying || isPaused || isPrepared)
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
)
