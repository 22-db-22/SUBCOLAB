package com.subcolab.android.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subcolab.android.BuildConfig
import com.subcolab.android.SubcolabApp
import com.subcolab.android.colab.AuthUiState
import com.subcolab.android.colab.HuggingFaceModelResolver
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.media.AudioLibraryScanner
import com.subcolab.android.media.AudiobookChapterParser
import com.subcolab.android.media.ExtractedTrackQuery
import com.subcolab.android.media.InspectedMediaFormats
import com.subcolab.android.media.LocalAudioExtractor
import com.subcolab.android.media.LyricsResolver
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.AudioPlaylist
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.AudioScanStatus
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookSettingsState
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.SleepTimerPreset
import com.subcolab.android.model.BatchSubtitleState
import com.subcolab.android.model.ColabModelRecipe
import com.subcolab.android.model.GeminiRegistryCache
import com.subcolab.android.model.JobPhase
import com.subcolab.android.model.JobProgressState
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.MediaClipDraftState
import com.subcolab.android.model.MediaClipSection
import com.subcolab.android.model.MediaDeleteOutcome
import com.subcolab.android.model.ModelRole
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.SavedAudioFolder
import com.subcolab.android.model.SavedPack
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.model.SubtitleRetranslateOptions
import com.subcolab.android.model.ThemeMode
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.model.TranscriptFontFamily
import com.subcolab.android.model.WhisperModels
import com.subcolab.android.model.WorkflowMode
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.service.LocalVideoImportResult
import com.subcolab.android.service.SubcolabForegroundService
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.MediaStoreSaver
import com.subcolab.android.util.SavedMediaResult
import com.subcolab.android.util.SubtitleManager
import com.subcolab.android.util.UrlUnwrapper
import com.subcolab.android.vault.VaultHideOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

sealed interface FormatProbeUiState {
    data object Idle : FormatProbeUiState
    data object Loading : FormatProbeUiState
    data class Success(val url: String, val formats: InspectedMediaFormats) : FormatProbeUiState
    data class Error(val message: String) : FormatProbeUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SubcolabApp
    private val coordinator = app.coordinator
    private val musicController = app.musicController
    private val authManager = app.authManager
    private val settingsRepo = app.settingsRepository

    val jobState: StateFlow<JobProgressState> = coordinator.state
    val playerState: StateFlow<JobProgressState> = coordinator.playerState
    val batchSubtitleState: StateFlow<BatchSubtitleState> = coordinator.batchSubtitleState
    val liveSrtRevision: StateFlow<Long> = coordinator.liveSrtRevision
    val playerSrtRevision: StateFlow<Long> = coordinator.playerSrtRevision
    val musicState: StateFlow<MusicPlaybackState> = musicController.state
    val musicPositionMs: StateFlow<Long> = musicController.state
        .map { it.positionMs }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Lazily, musicController.state.value.positionMs)
    val authState: StateFlow<AuthUiState> = authManager.authState
    val settings: StateFlow<AppSettings> = settingsRepo.settings
    val libraryPrefs: StateFlow<LibraryPrefsState> = app.privateStateStore.libraryPrefs
    val customModels: StateFlow<List<ColabModelRecipe>> = app.privateStateStore.customModels
    val isVaultUnlocked: StateFlow<Boolean> = coordinator.isVaultUnlockedFlow
    val geminiRegistry: StateFlow<GeminiRegistryCache> = app.privateStateStore.geminiRegistry
    val lastCrashText: StateFlow<String?> = AppLogger.lastCrashText
    val debugLogs: StateFlow<List<String>> = AppLogger.logs

    private val _highlightedVideoPackId = MutableStateFlow<String?>(null)
    val highlightedVideoPackId: StateFlow<String?> = _highlightedVideoPackId.asStateFlow()

    private val _keepScreenAwake = MutableStateFlow(false)
    val keepScreenAwake: StateFlow<Boolean> = _keepScreenAwake.asStateFlow()

    fun toggleKeepScreenAwake() {
        _keepScreenAwake.value = !_keepScreenAwake.value
        AppLogger.i("WakeLock", "Keep screen awake toggled ${if (_keepScreenAwake.value) "ON" else "OFF"}")
    }

    private val audioRescanSignal = MutableStateFlow(0)
    private val _audioScanStatus = MutableStateFlow(AudioScanStatus())
    val audioScanStatus: StateFlow<AudioScanStatus> = _audioScanStatus.asStateFlow()

    private val rawAudioTracks: StateFlow<List<AudioTrackItem>> = combine(
        coordinator.state
            .map { state ->
                state.savedPacks.filter { !it.isHiddenInVault && !it.isCancelled && !it.isError && it.hasAudioTrack }
            }
            .distinctUntilChanged(),
        settingsRepo.settings.map { it.customAudioFolders }.distinctUntilChanged(),
        audioRescanSignal,
    ) { packs, folders, _ ->
        packs to folders
    }.mapLatest { (packs, folders) ->
        _audioScanStatus.value = AudioScanStatus(
            isScanning = true,
            message = "Scanning audio folders...",
            trackCount = _audioScanStatus.value.trackCount,
        )
        val tracks = AudioLibraryScanner.scanRawAudioLibrary(app, packs, folders)
        _audioScanStatus.value = AudioScanStatus(
            isScanning = false,
            message = "Scanned ${tracks.size} audio track${if (tracks.size == 1) "" else "s"}",
            trackCount = tracks.size,
        )
        tracks
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val structuralLibraryPrefs = app.privateStateStore.libraryPrefs
        .map { Triple(it.podcastKeys, it.hiddenAudioKeys, it.metadataOverrides) }
        .distinctUntilChanged()

    val audioTracks: StateFlow<List<AudioTrackItem>> = combine(
        rawAudioTracks,
        structuralLibraryPrefs,
    ) { rawTracks, (podcastKeys, hiddenKeys, metadataOverrides) ->
        com.subcolab.android.model.CanonicalMediaIdentity.deduplicateTracks(
            AudioLibraryScanner.applyLibraryPrefsAndFilter(
                tracks = rawTracks,
                prefs = LibraryPrefsState(
                    podcastKeys = podcastKeys,
                    hiddenAudioKeys = hiddenKeys,
                    metadataOverrides = metadataOverrides,
                ),
            ),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val videoPodcastTracks: StateFlow<List<AudioTrackItem>> = combine(
        coordinator.state
            .map { state ->
                state.savedPacks.filter { !it.isHiddenInVault && !it.isCancelled && !it.isError && it.hasVideo }
            }
            .distinctUntilChanged(),
        structuralLibraryPrefs,
    ) { packs, (podcastKeys, _, metadataOverrides) ->
        if (packs.isEmpty() || podcastKeys.isEmpty()) return@combine emptyList()
        val out = ArrayList<AudioTrackItem>()
        for (pack in packs) {
            val packId = pack.effectiveId
            val vpKey = AppPrivateStateStore.videoPodcastKeyForPack(packId)
            if (vpKey !in podcastKeys) continue
            val videoUri = pack.mp4UriString?.takeIf { it.isNotBlank() }
                ?: pack.internalVideoPath?.takeIf { it.isNotBlank() }
                ?: pack.sourceUrl.takeIf { pack.isLocalVideo && it.isNotBlank() }
                ?: continue
            val keys = AppPrivateStateStore.buildVideoPackMatchKeys(packId)
            val metaOverride = com.subcolab.android.model.AudioLibraryHelpers.findMetadataOverride(keys, metadataOverrides)
            val thumb = com.subcolab.android.util.ThumbnailHelper.thumbPathIfExists(app, packId, pack.thumbnailPath)
            val base = AudioTrackItem(
                id = "vpack:$packId",
                title = pack.displayName,
                artist = pack.artist ?: if (pack.isLocalVideo) "Device Video" else null,
                album = pack.album,
                year = pack.uploadYear,
                uploadDate = pack.uploadDate,
                durationMs = pack.durationMs,
                uriString = videoUri,
                filePath = pack.internalVideoPath,
                coverArtPath = thumb,
                ext = "mp4",
                qualityLabel = if (pack.videoResolution > 0) "${pack.videoResolution}p Video" else "Video",
                sourceUrl = pack.sourceUrl.takeIf { !pack.isLocalVideo && it.startsWith("http") },
                packId = packId,
                lyricsPath = pack.effectiveLyricsPath,
                isFromSubcolab = !pack.isLocalVideo,
                folderLabel = if (pack.isLocalVideo) "Device Video" else "Movies/SUBCOLAB",
                playlistGroupName = pack.playlistGroupName,
                createdAtMs = pack.createdAtMs,
                isPodcast = true,
                matchKeys = keys,
                isVideo = hasActualVideoTrackForPack(pack),
            )
            out.add(com.subcolab.android.model.AudioLibraryHelpers.applyMetadataOverride(base, metaOverride))
        }
        out
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /**
     * Decoupled from `rawAudioTracks` and `structuralLibraryPrefs` so creating,
     * renaming, deleting, or editing virtual podcast folders NEVER triggers a disk rescan.
     */
    val podcastFolders: StateFlow<List<com.subcolab.android.model.PodcastFolder>> =
        app.privateStateStore.libraryPrefs
            .map { it.podcastFolders }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val videoFolders: StateFlow<List<com.subcolab.android.model.PodcastFolder>> =
        app.privateStateStore.libraryPrefs
            .map { it.videoFolders }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val podcastResumeStates: StateFlow<Map<String, PodcastResumeState>> = combine(
        audioTracks,
        videoPodcastTracks,
        app.privateStateStore.libraryPrefs.map { it.podcastResume }.distinctUntilChanged(),
    ) { tracks, videoPods, resumeMap ->
        if (resumeMap.isEmpty()) return@combine emptyMap()
        val out = LinkedHashMap<String, PodcastResumeState>()
        for (track in tracks + videoPods) {
            if (!track.isPodcast) continue
            val keys = track.matchKeys.ifEmpty {
                if (track.isVideo && !track.packId.isNullOrBlank()) {
                    AppPrivateStateStore.buildVideoPackMatchKeys(track.packId)
                } else {
                    AppPrivateStateStore.buildTrackMatchKeys(track)
                }
            }
            val state = keys.firstNotNullOfOrNull { resumeMap[it] } ?: continue
            out[track.id] = state
        }
        out
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    val podcastPositionsMs: StateFlow<Map<String, Long>> = combine(
        audioTracks,
        videoPodcastTracks,
        podcastResumeStates,
    ) { tracks, videoPods, resumeStates ->
        if (resumeStates.isEmpty()) return@combine emptyMap()
        val out = LinkedHashMap<String, Long>(resumeStates.size)
        for (track in tracks + videoPods) {
            if (!track.isPodcast) continue
            val resume = resumeStates[track.id] ?: continue
            if (resume.completed) {
                out[track.id] = 0L
            } else {
                val effectiveDur = maxOf(track.durationMs, resume.durationMs)
                val validPos = AppPrivateStateStore.resolveValidResumePositionMs(resume.positionMs, effectiveDur)
                if (validPos > 0L) {
                    out[track.id] = validPos
                }
            }
        }
        out
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    val recentAudioTracks: StateFlow<List<AudioTrackItem>> = combine(
        audioTracks,
        app.privateStateStore.libraryPrefs
            .map { it.recentTracks to it.removedRecentKeys }
            .distinctUntilChanged(),
    ) { tracks, (recentMap, removedKeys) ->
        if (recentMap.isEmpty()) return@combine emptyList()
        tracks.mapNotNull { track ->
            if (track.isPodcast) return@mapNotNull null
            val keys = track.matchKeys.ifEmpty { AppPrivateStateStore.buildTrackMatchKeys(track) }
            if (keys.any { it in removedKeys }) return@mapNotNull null
            val playedAt = keys.mapNotNull { recentMap[it] }.maxOrNull() ?: 0L
            if (playedAt <= 0L) return@mapNotNull null
            track.copy(lastPlayedAtMs = playedAt)
        }.sortedWith(
            compareByDescending<AudioTrackItem> { it.lastPlayedAtMs }
                .thenByDescending { it.createdAtMs }
                .thenBy { it.title.lowercase() },
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val initialUrl = if (coordinator.state.value.mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES) {
        ""
    } else {
        coordinator.state.value.currentUrl
    }
    private val _urlInput = MutableStateFlow(initialUrl)
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _selectedLang = MutableStateFlow(
        coordinator.state.value.sourceLang
            .takeIf { it.isNotBlank() && it != "auto" }
            ?: settingsRepo.settings.value.defaultSourceLang.ifBlank { "auto" },
    )
    val selectedLang: StateFlow<String> = _selectedLang.asStateFlow()

    private val _selectedLocalVideoUri = MutableStateFlow(
        if (coordinator.state.value.mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES) {
            coordinator.state.value.currentUrl.takeIf { it.isNotBlank() }
        } else null,
    )
    val selectedLocalVideoUri: StateFlow<String?> = _selectedLocalVideoUri.asStateFlow()

    private val _selectedLocalVideoName = MutableStateFlow(coordinator.state.value.selectedLocalVideoName)
    val selectedLocalVideoName: StateFlow<String?> = _selectedLocalVideoName.asStateFlow()

    private val _clipDraft = MutableStateFlow(MediaClipDraftState())
    val clipDraft: StateFlow<MediaClipDraftState> = _clipDraft.asStateFlow()

    fun updateClipDraft(transform: (MediaClipDraftState) -> MediaClipDraftState) {
        _clipDraft.update(transform)
    }

    private val _formatProbeState = MutableStateFlow<FormatProbeUiState>(FormatProbeUiState.Idle)
    val formatProbeState: StateFlow<FormatProbeUiState> = _formatProbeState.asStateFlow()
    private var formatProbeJob: Job? = null

    fun setUrlInput(raw: String) {
        val prev = _urlInput.value
        _urlInput.value = raw
        if (raw.trim() != prev.trim()) {
            formatProbeJob?.cancel()
            _formatProbeState.value = FormatProbeUiState.Idle
        }
    }

    fun probeFormatsForUrl(rawUrl: String = _urlInput.value) {
        val cleanUrl = UrlUnwrapper.extractAndUnwrap(rawUrl).trim()
        if (!UrlUnwrapper.isValidVideoUrl(cleanUrl)) {
            _formatProbeState.value = FormatProbeUiState.Error("Paste a valid video or audio URL first.")
            return
        }
        formatProbeJob?.cancel()
        _formatProbeState.value = FormatProbeUiState.Loading
        formatProbeJob = viewModelScope.launch {
            coordinator.inspectFormatsForUrl(cleanUrl)
                .onSuccess { inspected ->
                    _formatProbeState.value = FormatProbeUiState.Success(url = cleanUrl, formats = inspected)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _formatProbeState.value = FormatProbeUiState.Error(err.message ?: "Format check failed.")
                }
        }
    }

    fun setSelectedLang(langCodeOrName: String) {
        _selectedLang.value = langCodeOrName.ifBlank { "auto" }
    }

    private fun validatedClipSectionOrNull(): MediaClipSection? {
        val (section, error) = _clipDraft.value.resolve()
        return if (error == null) section else null
    }

    fun startTranslationJob(
        workflowMode: WorkflowMode = WorkflowMode.WATCH_NOW,
        cleanAudio: Boolean = settingsRepo.settings.value.cleanAudio,
        vocalBoost: Boolean = settingsRepo.settings.value.defaultVocalBoost,
        highPrecisionBeam: Boolean = settingsRepo.settings.value.defaultHighPrecisionBeam,
    ) {
        val s = settingsRepo.settings.value
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = workflowMode,
            fromExternalShare = false,
            reusePreviousCache = false,
            subtitleOptions = SubtitleRetranslateOptions(
                sourceLang = _selectedLang.value,
                cleanAudio = cleanAudio,
                vocalBoost = vocalBoost,
                includeOriginal = s.defaultIncludeOriginalSubs,
                modelId = WhisperModels.normalize(s.modelId),
                beamSize = if (highPrecisionBeam) 8 else 5,
                qualityMode = s.subtitleQualityMode,
                transcribeModelId = s.transcribeModelId,
                translateModelId = s.translateModelId,
            ),
            videoMaxHeight = s.defaultVideoMaxHeight,
            clipSection = validatedClipSectionOrNull(),
        )
    }

    fun startWatchNowJob(
        cleanAudio: Boolean = settingsRepo.settings.value.cleanAudio,
        vocalBoost: Boolean = settingsRepo.settings.value.defaultVocalBoost,
        highPrecisionBeam: Boolean = settingsRepo.settings.value.defaultHighPrecisionBeam,
    ) = startTranslationJob(
        workflowMode = WorkflowMode.WATCH_NOW,
        cleanAudio = cleanAudio,
        vocalBoost = vocalBoost,
        highPrecisionBeam = highPrecisionBeam,
    )

    fun startDownloadJob(
        maxHeight: Int = settingsRepo.settings.value.defaultVideoMaxHeight,
        cleanAudio: Boolean = settingsRepo.settings.value.cleanAudio,
        vocalBoost: Boolean = settingsRepo.settings.value.defaultVocalBoost,
        highPrecisionBeam: Boolean = settingsRepo.settings.value.defaultHighPrecisionBeam,
    ) {
        val s = settingsRepo.settings.value
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = WorkflowMode.DOWNLOAD_AND_TRANSLATE,
            fromExternalShare = false,
            reusePreviousCache = false,
            subtitleOptions = SubtitleRetranslateOptions(
                sourceLang = _selectedLang.value,
                cleanAudio = cleanAudio,
                vocalBoost = vocalBoost,
                includeOriginal = s.defaultIncludeOriginalSubs,
                modelId = WhisperModels.normalize(s.modelId),
                beamSize = if (highPrecisionBeam) 8 else 5,
                qualityMode = s.subtitleQualityMode,
                transcribeModelId = s.transcribeModelId,
                translateModelId = s.translateModelId,
            ),
            videoMaxHeight = maxHeight,
            clipSection = validatedClipSectionOrNull(),
        )
    }

    fun startDirectVideoJob(
        maxHeight: Int = settingsRepo.settings.value.defaultVideoMaxHeight,
        targetDestination: com.subcolab.android.model.MediaDownloadDestination? = null,
        targetFolderId: String? = null,
    ) {
        val prefs = app.privateStateStore.libraryPrefs.value
        val resolvedDest = com.subcolab.android.model.DownloadDestinationRouter.resolveVideoDestination(
            targetDestination ?: prefs.lastVideoDownloadDest,
        )
        val resolvedFolder = com.subcolab.android.model.DownloadDestinationRouter.resolveValidFolderId(
            destination = resolvedDest,
            folderId = targetFolderId ?: if (targetDestination == null) prefs.lastVideoDownloadFolderId else null,
            videoFolders = prefs.videoFolders,
            podcastFolders = prefs.podcastFolders,
        )
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = WorkflowMode.DIRECT_VIDEO_ONLY,
            fromExternalShare = false,
            reusePreviousCache = false,
            videoMaxHeight = maxHeight,
            clipSection = validatedClipSectionOrNull(),
            targetDestination = resolvedDest,
            targetFolderId = resolvedFolder,
        )
    }

    fun startDirectAudioJob(
        audioQualityOverride: AudioQualityPreference? = null,
        targetDestination: com.subcolab.android.model.MediaDownloadDestination? = null,
        targetFolderId: String? = null,
    ) {
        val prefs = app.privateStateStore.libraryPrefs.value
        val resolvedDest = com.subcolab.android.model.DownloadDestinationRouter.resolveAudioDestination(
            targetDestination ?: prefs.lastAudioDownloadDest,
        )
        val resolvedFolder = com.subcolab.android.model.DownloadDestinationRouter.resolveValidFolderId(
            destination = resolvedDest,
            folderId = targetFolderId ?: if (targetDestination == null) prefs.lastAudioDownloadFolderId else null,
            videoFolders = prefs.videoFolders,
            podcastFolders = prefs.podcastFolders,
        )
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = WorkflowMode.DIRECT_AUDIO_ONLY,
            fromExternalShare = false,
            reusePreviousCache = false,
            clipSection = validatedClipSectionOrNull(),
            audioQualityOverride = audioQualityOverride,
            targetDestination = resolvedDest,
            targetFolderId = resolvedFolder,
        )
    }

    fun selectLocalVideo(uri: Uri) {
        _selectedLocalVideoUri.value = uri.toString()
        _selectedLocalVideoName.value = LocalAudioExtractor.resolveDisplayName(app, uri)
    }

    fun clearSelectedLocalVideo() {
        _selectedLocalVideoUri.value = null
        _selectedLocalVideoName.value = null
    }

    fun startLocalVideoJob(
        cleanAudio: Boolean = settingsRepo.settings.value.cleanAudio,
        vocalBoost: Boolean = settingsRepo.settings.value.defaultVocalBoost,
        highPrecisionBeam: Boolean = settingsRepo.settings.value.defaultHighPrecisionBeam,
    ) {
        val uri = _selectedLocalVideoUri.value ?: return
        val s = settingsRepo.settings.value
        coordinator.startLocalVideoJob(
            videoUriString = uri,
            sourceLang = _selectedLang.value,
            qualityMode = s.subtitleQualityMode,
            subtitleOptions = SubtitleRetranslateOptions(
                sourceLang = _selectedLang.value,
                cleanAudio = cleanAudio,
                vocalBoost = vocalBoost,
                includeOriginal = s.defaultIncludeOriginalSubs,
                modelId = WhisperModels.normalize(s.modelId),
                beamSize = if (highPrecisionBeam) 8 else 5,
                qualityMode = s.subtitleQualityMode,
                transcribeModelId = s.transcribeModelId,
                translateModelId = s.translateModelId,
            ),
        )
    }

    fun highlightVideoPack(packId: String?) {
        _highlightedVideoPackId.value = packId
    }

    fun importLocalVideoToLibraryWithResult(uri: Uri, onComplete: (LocalVideoImportResult) -> Unit = {}) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                coordinator.importLocalVideoToLibraryWithResult(uri)
            }
            if (result is LocalVideoImportResult.Imported) {
                _highlightedVideoPackId.value = result.pack.effectiveId
            }
            onComplete(result)
        }
    }

    fun importLocalVideoToLibrary(uri: Uri, onComplete: (SavedPack?) -> Unit = {}) {
        importLocalVideoToLibraryWithResult(uri) { result ->
            onComplete((result as? LocalVideoImportResult.Imported)?.pack)
        }
    }

    fun importMultipleLocalVideosToLibraryDetailed(
        uris: List<Uri>,
        onComplete: (List<SavedPack>, Boolean, String?) -> Unit = { _, _, _ -> },
    ) {
        viewModelScope.launch {
            val (packs, needsPerm, pickerName) = withContext(Dispatchers.IO) {
                val imported = mutableListOf<SavedPack>()
                var permNeeded = false
                var firstPickerName: String? = null
                for (uri in uris) {
                    when (val res = coordinator.importLocalVideoToLibraryWithResult(uri)) {
                        is LocalVideoImportResult.Imported -> {
                            imported += res.pack
                            if (res.needsVideoPermission) permNeeded = true
                        }
                        is LocalVideoImportResult.NeedsInAppPicker -> {
                            if (firstPickerName == null) firstPickerName = res.displayName
                        }
                        is LocalVideoImportResult.Failed -> Unit
                    }
                }
                Triple(imported.toList(), permNeeded, firstPickerName)
            }
            packs.firstOrNull()?.let { _highlightedVideoPackId.value = it.effectiveId }
            onComplete(packs, needsPerm, pickerName)
        }
    }

    fun importMultipleLocalVideosToLibrary(uris: List<Uri>, onComplete: (List<SavedPack>) -> Unit = {}) {
        importMultipleLocalVideosToLibraryDetailed(uris) { packs, _, _ ->
            onComplete(packs)
        }
    }

    /**
     * Imports local video URI(s) via the Videos tab compact `+` button, deduplicating cleanly
     * and assigning newly added items to [targetFolderId] when inside a nested folder.
     */
    fun importLocalVideosIntoFolder(
        uris: List<Uri>,
        targetFolderId: String?,
        onComplete: (addedCount: Int, duplicateCount: Int, failedCount: Int) -> Unit = { _, _, _ -> },
    ) {
        if (uris.isEmpty()) {
            onComplete(0, 0, 0)
            return
        }
        viewModelScope.launch {
            val (addedPacks, dupCount, failCount) = withContext(Dispatchers.IO) {
                val added = mutableListOf<SavedPack>()
                var dups = 0
                var fails = 0
                for (uri in uris) {
                    when (val res = coordinator.importLocalVideoToLibraryWithResult(uri)) {
                        is LocalVideoImportResult.Imported -> {
                            if (res.alreadyInLibrary) {
                                dups++
                            } else {
                                added += res.pack
                            }
                            if (!targetFolderId.isNullOrBlank()) {
                                app.privateStateStore.addItemsToVideoFolder(
                                    folderId = targetFolderId,
                                    itemKeys = listOf(res.pack.effectiveId),
                                )
                            }
                        }
                        else -> fails++
                    }
                }
                Triple(added.toList(), dups, fails)
            }
            addedPacks.firstOrNull()?.let { _highlightedVideoPackId.value = it.effectiveId }
            onComplete(addedPacks.size, dupCount, failCount)
        }
    }

    /**
     * Imports audio or video URI(s) directly into Podcasts (and [targetFolderId] when inside a folder)
     * with canonical deduplication and zero unnecessary disk rescans.
     */
    fun importPodcastUrisIntoFolder(
        uris: List<Uri>,
        targetFolderId: String?,
        onComplete: (addedCount: Int, duplicateCount: Int, failedCount: Int) -> Unit = { _, _, _ -> },
    ) {
        if (uris.isEmpty()) {
            onComplete(0, 0, 0)
            return
        }
        viewModelScope.launch {
            val (added, dups, fails) = withContext(Dispatchers.IO) {
                val existingPacks = coordinator.state.value.savedPacks
                var addedCount = 0
                var dupCount = 0
                var failCount = 0
                for (uri in uris) {
                    val probe = LocalAudioExtractor.inspectLocalMediaUri(app, uri)
                    val isVideo = probe.hasVideo
                    if (isVideo) {
                        when (val res = coordinator.importLocalVideoToLibraryWithResult(uri)) {
                            is LocalVideoImportResult.Imported -> {
                                val packId = res.pack.effectiveId
                                val alreadyPod = app.privateStateStore.isVideoPackPodcast(packId)
                                if (res.alreadyInLibrary && alreadyPod) {
                                    dupCount++
                                } else {
                                    addedCount++
                                }
                                app.privateStateStore.moveVideoPackToDestination(
                                    packId = packId,
                                    targetTab = com.subcolab.android.model.MoveDestinationTab.PODCASTS,
                                    targetFolderId = targetFolderId,
                                )
                            }
                            else -> failCount++
                        }
                    } else {
                        val candidateKeys = com.subcolab.android.model.CanonicalMediaIdentity.buildKeysForCandidate(
                            uriString = uri.toString(),
                            filePath = null,
                            displayName = probe.displayName,
                            fileSizeBytes = probe.sizeBytes,
                        )
                        val matchingExistingTrack = audioTracks.value.firstOrNull { tr ->
                            tr.uriString == uri.toString() ||
                                com.subcolab.android.model.CanonicalMediaIdentity.keysOverlap(
                                    candidateKeys,
                                    com.subcolab.android.model.CanonicalMediaIdentity.buildKeysForCandidate(
                                        uriString = tr.uriString,
                                        filePath = tr.filePath,
                                        displayName = tr.title,
                                        fileSizeBytes = 0L,
                                    ),
                                )
                        }
                        if (matchingExistingTrack != null) {
                            if (matchingExistingTrack.isPodcast) dupCount++ else addedCount++
                            app.privateStateStore.moveTrackToDestination(
                                track = matchingExistingTrack,
                                targetTab = com.subcolab.android.model.MoveDestinationTab.PODCASTS,
                                targetFolderId = targetFolderId,
                            )
                        } else {
                            val imported = coordinator.importSharedOrLocalAudioTrack(uri)
                            if (imported != null) {
                                val wasDup = existingPacks.any { it.effectiveId == imported.packId }
                                if (wasDup && app.privateStateStore.isTrackPodcast(imported.matchKeys)) {
                                    dupCount++
                                } else {
                                    addedCount++
                                }
                                app.privateStateStore.moveTrackToDestination(
                                    track = imported,
                                    targetTab = com.subcolab.android.model.MoveDestinationTab.PODCASTS,
                                    targetFolderId = targetFolderId,
                                )
                            } else {
                                failCount++
                            }
                        }
                    }
                }
                Triple(addedCount, dupCount, failCount)
            }
            onComplete(added, dups, fails)
        }
    }

    /**
     * Imports audio URI(s) directly into the Audio tab, deduplicating cleanly against existing items.
     */
    fun importMultipleAudioUris(
        uris: List<Uri>,
        onComplete: (addedCount: Int, duplicateCount: Int, failedCount: Int) -> Unit = { _, _, _ -> },
    ) {
        if (uris.isEmpty()) {
            onComplete(0, 0, 0)
            return
        }
        viewModelScope.launch {
            val (added, dups, fails) = withContext(Dispatchers.IO) {
                val existingIds = coordinator.state.value.savedPacks.map { it.effectiveId }.toSet()
                val currentTracks = audioTracks.value
                var addedCount = 0
                var dupCount = 0
                var failCount = 0
                for (uri in uris) {
                    val uriStr = uri.toString()
                    val probe = LocalAudioExtractor.inspectLocalMediaUri(app, uri)
                    val candidateKeys = com.subcolab.android.model.CanonicalMediaIdentity.buildKeysForCandidate(
                        uriString = uriStr,
                        filePath = null,
                        displayName = probe.displayName,
                        fileSizeBytes = probe.sizeBytes,
                    )
                    val alreadyInLibrary = currentTracks.any { tr ->
                        tr.uriString == uriStr ||
                            com.subcolab.android.model.CanonicalMediaIdentity.keysOverlap(
                                candidateKeys,
                                com.subcolab.android.model.CanonicalMediaIdentity.buildKeysForCandidate(
                                    uriString = tr.uriString,
                                    filePath = tr.filePath,
                                    displayName = tr.title,
                                    fileSizeBytes = 0L,
                                ),
                            )
                    }
                    if (alreadyInLibrary) {
                        dupCount++
                    } else {
                        val imported = coordinator.importSharedOrLocalAudioTrack(uri)
                        if (imported != null) {
                            if (imported.packId != null && imported.packId in existingIds) {
                                dupCount++
                            } else {
                                addedCount++
                            }
                        } else {
                            failCount++
                        }
                    }
                }
                Triple(addedCount, dupCount, failCount)
            }
            onComplete(added, dups, fails)
        }
    }

    fun extractAudioFromVideoPack(packId: String, onComplete: (Result<SavedPack>) -> Unit = {}) {
        viewModelScope.launch {
            val res = coordinator.extractAudioFromVideoPack(packId)
            if (res.isSuccess) {
                rescanAudioLibrary()
            }
            onComplete(res)
        }
    }

    fun hasCustomVaultPin(): Boolean = app.hiddenVaultManager.hasCustomPin()

    fun unlockVaultWithPin(pin: String): Boolean = app.hiddenVaultManager.unlockWithPin(pin)

    fun setupVaultPinAndUnlock(newPin: String): Boolean = app.hiddenVaultManager.setupPinAndUnlock(newPin)

    fun changeVaultPin(currentOrMasterPin: String, newPin: String): Boolean =
        app.vaultPinStore.changePin(currentOrMasterPin, newPin)

    fun lockVault() {
        app.hiddenVaultManager.lockVault()
    }

    fun setVaultDeletePromptActive(active: Boolean) {
        app.hiddenVaultManager.setDeletePromptActive(active)
    }

    fun hideVideoPackToVault(packId: String, onComplete: (Result<VaultHideOutcome>) -> Unit) {
        viewModelScope.launch {
            val res = coordinator.hideVideoPackToVault(packId)
            if (res.isSuccess) {
                rescanAudioLibrary()
            }
            onComplete(res)
        }
    }

    fun unhideVideoPackFromVault(packId: String, onComplete: (Result<SavedPack>) -> Unit) {
        viewModelScope.launch {
            val res = coordinator.unhideVideoPackFromVault(packId)
            res.onSuccess { restoredPack ->
                _highlightedVideoPackId.value = restoredPack.effectiveId
                rescanAudioLibrary()
            }
            onComplete(res)
        }
    }

    fun redownloadPackVideo(packId: String, maxHeight: Int = settingsRepo.settings.value.defaultVideoMaxHeight) {
        coordinator.redownloadPackVideo(packId, maxHeight)
    }

    fun redownloadPackAudio(packId: String, formatId: String? = null) {
        coordinator.redownloadPackAudio(packId, formatId)
    }

    fun resumeFailedPackDownload(packId: String) {
        coordinator.resumeFailedPackDownload(packId)
    }

    fun renameSavedPack(packId: String, newName: String): Boolean {
        val ok = coordinator.renameSavedPack(packId, newName)
        if (ok) {
            val clean = MediaStoreSaver.sanitizeFileStem(newName).replace('_', ' ')
            musicController.updateTrackMetadataIfPresent(packId, clean)
        }
        return ok
    }

    fun editAudioTrackMetadata(
        track: AudioTrackItem,
        title: String,
        artist: String?,
        album: String?,
        year: String?,
        renameFile: Boolean,
    ): Boolean {
        val updated = coordinator.editAudioTrackMetadata(
            track = track,
            newTitleRaw = title,
            newArtistRaw = artist,
            newAlbumRaw = album,
            newYearRaw = year,
            renameFile = renameFile,
        ) ?: return false
        musicController.updateEditedTrackMetadata(track, updated)
        return true
    }

    fun retranslatePackSubtitles(packId: String, options: SubtitleRetranslateOptions) {
        coordinator.retranslatePackSubtitles(packId, options)
    }

    fun startBatchSubtitleJob(packIds: List<String>, options: SubtitleRetranslateOptions): Boolean {
        return coordinator.startBatchSubtitleJob(packIds, options)
    }

    fun retryFailedBatchSubtitles(): Boolean {
        return coordinator.retryFailedBatchSubtitles()
    }

    fun skipCurrentBatchSubtitleItem() {
        coordinator.skipCurrentBatchSubtitleItem()
    }

    fun cancelBatchSubtitleJob() {
        coordinator.cancelBatchSubtitleJob()
    }

    fun dismissBatchSubtitleState() {
        coordinator.dismissBatchSubtitleState()
    }

    fun openSavedPackInPlayer(packId: String): Boolean {
        return coordinator.openSavedPackInPlayer(packId)
    }

    fun isPackMissingVideoPermission(packId: String): Boolean {
        return coordinator.isPackMissingVideoPermission(packId)
    }

    fun refreshLocalMediaPacksAfterPermissionGrant() {
        coordinator.refreshLocalMediaPacksAfterPermissionGrant()
    }

    fun ensurePackThumbnail(packId: String) {
        coordinator.ensurePackThumbnail(packId)
    }

    fun deletePackPermanently(packId: String) {
        deleteSavedPack(packId = packId, alsoDeleteFromDeviceStorage = true)
    }

    fun deleteSavedPack(
        packId: String,
        alsoDeleteFromDeviceStorage: Boolean,
        onComplete: (MediaDeleteOutcome) -> Unit = {},
    ) {
        viewModelScope.launch {
            val outcome = coordinator.deleteSavedPack(
                packId = packId,
                alsoDeleteFromDeviceStorage = alsoDeleteFromDeviceStorage,
            )
            if (outcome.removedFromApp) {
                musicController.removeTrackMatching(packId = packId)
            }
            onComplete(outcome)
        }
    }

    fun deleteAudioTrack(
        track: AudioTrackItem,
        alsoDeleteFromDeviceStorage: Boolean,
        onComplete: (MediaDeleteOutcome) -> Unit = {},
    ) {
        viewModelScope.launch {
            val outcome = coordinator.deleteAudioTrack(
                track = track,
                alsoDeleteFromDeviceStorage = alsoDeleteFromDeviceStorage,
            )
            if (outcome.removedFromApp) {
                musicController.removeTracksByKeys(
                    targetIds = setOfNotNull(track.id, track.packId, track.packId?.let { "pack:$it" }),
                    matchKeys = AppPrivateStateStore.buildTrackMatchKeys(track),
                    uriStrings = setOfNotNull(track.uriString, track.filePath),
                )
            }
            onComplete(outcome)
        }
    }

    // ---- Audio Music Player & Queue & Playlists ----

    fun playAudioTrack(track: AudioTrackItem, queue: List<AudioTrackItem> = audioTracks.value) {
        val effectiveQueue = if (queue.any { it.id == track.id }) queue else listOf(track)
        musicController.playTrack(track, effectiveQueue)
    }

    fun playAllAudioTracks(tracks: List<AudioTrackItem> = audioTracks.value) {
        val first = tracks.firstOrNull() ?: return
        musicController.playTrack(first, tracks)
    }

    private fun resolveGlobalTrackForQueue(track: AudioTrackItem): AudioTrackItem {
        val allTracks = audioTracks.value + videoPodcastTracks.value
        val key = MusicPlaybackController.canonicalQueueKey(track)
        return MusicPlaybackController.resolveGlobalPodcastTrack(key, allTracks) ?: track
    }

    fun playNextAudio(track: AudioTrackItem) {
        musicController.playNext(resolveGlobalTrackForQueue(track))
    }

    fun addAudioToQueue(track: AudioTrackItem) {
        musicController.addToQueue(resolveGlobalTrackForQueue(track))
    }

    fun jumpToQueueIndex(index: Int) {
        musicController.jumpToQueueIndex(index)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        musicController.moveQueueItem(fromIndex, toIndex)
    }

    fun removeQueueItem(index: Int) {
        musicController.removeQueueItem(index)
    }

    fun toggleMusicPlayPause() {
        musicController.togglePlayPause()
    }

    fun seekMusic(positionMs: Long) {
        musicController.seekTo(positionMs)
    }

    fun seekMusicBy(deltaMs: Long) {
        musicController.seekBy(deltaMs)
    }

    fun nextMusic() {
        musicController.next()
    }

    fun prevMusic() {
        musicController.previous()
    }

    fun toggleMusicShuffle() {
        musicController.toggleShuffle()
    }

    fun cycleMusicRepeat() {
        musicController.cycleRepeatMode()
    }

    fun setMusicSpeed(speed: Float) {
        musicController.setPlaybackSpeed(speed)
    }

    fun setPodcastPlaybackSpeed(speed: Float) {
        musicController.setPodcastPlaybackSpeed(speed)
    }

    // ---- Audiobooks (v3.0.0) ----

    fun importAudiobooks(
        uris: List<Uri>,
        asSingleMultiFileBook: Boolean,
        onComplete: (addedCount: Int, duplicateCount: Int, failedCount: Int) -> Unit = { _, _, _ -> },
    ) {
        if (uris.isEmpty()) {
            onComplete(0, 0, 0)
            return
        }
        viewModelScope.launch {
            val (added, dups, fails) = withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                if (asSingleMultiFileBook) {
                    val chapters = ArrayList<AudiobookChapter>(uris.size)
                    var bookTitle: String? = null
                    var bookAuthor: String? = null
                    var bookCoverArtPath: String? = null
                    var fails = 0
                    uris.forEachIndexed { idx, uri ->
                        runCatching {
                            val parsed = AudiobookChapterParser.parseUri(app, uri)
                            if (bookTitle.isNullOrBlank()) bookTitle = parsed.title
                            if (bookAuthor.isNullOrBlank()) bookAuthor = parsed.author
                            if (bookCoverArtPath.isNullOrBlank()) bookCoverArtPath = parsed.coverArtPath
                            val firstCh = parsed.chapters.firstOrNull()
                            chapters.add(
                                AudiobookChapter(
                                    id = "ch_${now}_$idx",
                                    title = if (uris.size == 1 && firstCh != null) firstCh.title else parsed.title,
                                    uriString = uri.toString(),
                                    filePath = firstCh?.filePath,
                                    startOffsetMs = 0L,
                                    durationMs = parsed.durationMs,
                                    fileSizeBytes = parsed.fileSizeBytes,
                                ),
                            )
                        }.onFailure {
                            fails++
                        }
                    }
                    if (chapters.isEmpty()) {
                        Triple(0, 0, fails.coerceAtLeast(1))
                    } else {
                        val book = AudiobookEntry(
                            id = "abook_${java.util.UUID.randomUUID().toString().take(12)}",
                            title = bookTitle?.takeIf { it.isNotBlank() } ?: "Audiobook",
                            author = bookAuthor,
                            coverArtPath = bookCoverArtPath,
                            chapters = chapters,
                            totalDurationMs = chapters.sumOf { it.durationMs.coerceAtLeast(0L) },
                            addedAtMs = now,
                        )
                        val addedCount = app.privateStateStore.addAudiobooks(listOf(book))
                        val dupCount = if (addedCount == 0) 1 else 0
                        Triple(addedCount, dupCount, fails)
                    }
                } else {
                    val newBooks = ArrayList<AudiobookEntry>(uris.size)
                    var fails = 0
                    uris.forEach { uri ->
                        runCatching {
                            val parsed = AudiobookChapterParser.parseUri(app, uri)
                            AudiobookEntry(
                                id = "abook_${java.util.UUID.randomUUID().toString().take(12)}",
                                title = parsed.title,
                                author = parsed.author,
                                coverArtPath = parsed.coverArtPath,
                                chapters = parsed.chapters,
                                totalDurationMs = parsed.durationMs,
                                addedAtMs = now,
                            )
                        }.onSuccess { newBooks.add(it) }
                            .onFailure { fails++ }
                    }
                    val addedCount = app.privateStateStore.addAudiobooks(newBooks)
                    val dupCount = (newBooks.size - addedCount).coerceAtLeast(0)
                    Triple(addedCount, dupCount, fails)
                }
            }
            onComplete(added, dups, fails)
        }
    }

    private val audiobookBackfillAttemptedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun backfillMissingAudiobookMetadata(bookId: String) {
        if (!audiobookBackfillAttemptedIds.add(bookId)) return
        val existing = app.privateStateStore.getAudiobookById(bookId) ?: return
        val needsCover = existing.coverArtPath.isNullOrBlank() || !java.io.File(existing.coverArtPath).isFile
        val needsChpl = !existing.isMultiFileBook && existing.chapters.size <= 1
        if (!needsCover && !needsChpl) return
        val firstCh = existing.chapters.firstOrNull() ?: return
        val uri = runCatching { Uri.parse(firstCh.uriString) }.getOrNull() ?: return
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    AudiobookChapterParser.parseUri(
                        context = app,
                        uri = uri,
                        fallbackFilePath = firstCh.filePath,
                    )
                }.getOrNull()
            } ?: return@launch
            val nextCover = if (needsCover) parsed.coverArtPath else existing.coverArtPath
            val nextChapters = if (needsChpl && parsed.chapters.size > 1) parsed.chapters else existing.chapters
            val nextTotal = maxOf(existing.totalDurationMs, parsed.durationMs)
            val nextAuthor = existing.author?.takeIf { it.isNotBlank() } ?: parsed.author
            if (nextCover != existing.coverArtPath ||
                nextChapters.size != existing.chapters.size ||
                nextTotal != existing.totalDurationMs ||
                nextAuthor != existing.author
            ) {
                app.privateStateStore.updateAudiobook(bookId) { cur ->
                    cur.copy(
                        coverArtPath = nextCover,
                        author = nextAuthor,
                        chapters = if (needsChpl && parsed.chapters.size > 1 && cur.chapters.size <= 1) {
                            parsed.chapters
                        } else {
                            cur.chapters
                        },
                        totalDurationMs = maxOf(cur.totalDurationMs, parsed.durationMs),
                    )
                }
            }
        }
    }

    fun playAudiobook(book: AudiobookEntry, chapterIndex: Int = book.resolvedChapterIndex, seekPositionMs: Long? = null) {
        musicController.playAudiobook(book, chapterIndex, seekPositionMs)
    }

    fun setAudiobookPlaybackSpeed(bookId: String, speed: Float) {
        musicController.setAudiobookPlaybackSpeed(bookId, speed)
    }

    fun undoAudiobookJump(bookId: String): Boolean {
        return musicController.undoAudiobookJump(bookId)
    }

    fun setAudiobookSleepTimer(preset: SleepTimerPreset) {
        musicController.setSleepTimerPreset(preset)
    }

    fun setAudiobookVolumeBoost(enabled: Boolean) {
        musicController.setVolumeBoostEnabled(enabled)
    }

    fun updateAudiobookSettings(transform: (AudiobookSettingsState) -> AudiobookSettingsState) {
        app.privateStateStore.updateAudiobookSettings(transform)
    }

    fun reorderAudiobookChapters(bookId: String, fromIndex: Int, toIndex: Int) {
        app.privateStateStore.reorderAudiobookChapters(bookId, fromIndex, toIndex)
    }

    fun removeAudiobookChapter(bookId: String, chapterIndex: Int) {
        app.privateStateStore.removeAudiobookChapter(bookId, chapterIndex)
    }

    fun markAudiobookCompleted(bookId: String) {
        val book = app.privateStateStore.getAudiobookById(bookId) ?: return
        app.privateStateStore.saveAudiobookProgress(
            bookId = bookId,
            chapterIndex = book.chapters.lastIndex.coerceAtLeast(0),
            positionMs = book.chapters.lastOrNull()?.durationMs ?: book.resolvedTotalDurationMs,
            completed = true,
        )
    }

    fun resetAudiobookProgress(bookId: String) {
        app.privateStateStore.updateAudiobook(bookId) { cur ->
            cur.copy(
                currentChapterIndex = 0,
                currentPositionMs = 0L,
                completed = false,
                lastPlayedAtMs = 0L,
            )
        }
    }

    fun moveAudiobookToDestination(
        book: AudiobookEntry,
        targetTab: MoveDestinationTab,
        targetFolderId: String? = null,
    ) {
        if (targetTab == MoveDestinationTab.AUDIOBOOKS) return
        val firstTrack = com.subcolab.android.model.AudiobookEngineHelpers.toAudioTrackItem(book, 0)
        app.privateStateStore.moveTrackToDestination(firstTrack, targetTab, targetFolderId)
        deleteAudiobook(book.id)
    }

    fun deleteAudiobook(bookId: String) {
        app.coordinator.cancelAudiobookSync(onlyBookId = bookId)
        val removed = app.privateStateStore.deleteAudiobookAndPurge(bookId)
        if (removed != null) {
            musicController.removeTracksByKeys(
                targetIds = setOf(removed.id, "abook:${removed.id}") +
                    removed.chapters.map { "abook:${removed.id}:${it.id}" },
                matchKeys = removed.matchKeys,
                uriStrings = removed.chapters.flatMap { listOfNotNull(it.uriString, it.filePath) }.toSet(),
            )
        }
    }

    val audiobookSyncState = app.coordinator.audiobookSyncState

    fun updateAudiobookEntry(bookId: String, transform: (AudiobookEntry) -> AudiobookEntry) {
        app.privateStateStore.updateAudiobook(bookId, transform)
    }

    fun attachAudiobookEbook(
        bookId: String,
        uriString: String,
        format: com.subcolab.android.model.EbookFormat,
        displayName: String,
    ) {
        val syncDir = java.io.File(app.filesDir, com.subcolab.android.model.EbookSyncHelpers.AUDIOBOOK_SYNC_DIR_NAME)
        app.privateStateStore.updateAudiobook(bookId) { cur ->
            val migrated = com.subcolab.android.model.EbookSyncHelpers.migrateLegacySyncMapFiles(
                syncDir = syncDir,
                bookId = cur.id,
                legacySyncMapPath = cur.syncMapPath,
            )
            // Clear ONLY eBook sync when attaching a different eBook; preserve saved Whisper transcript.json!
            cur.ebookSyncPath?.let { path -> runCatching { java.io.File(path).takeIf { it.exists() }?.delete() } }
            migrated.ebookSyncFile?.let { file -> runCatching { file.takeIf { it.exists() }?.delete() } }
            val preservedTranscriptPath = cur.transcriptPath ?: migrated.transcriptFile?.absolutePath
            val preservedTranscriptLabel = cur.transcriptModeLabel ?: if (preservedTranscriptPath != null) "Whisper Turbo" else null
            cur.copy(
                ebookUriString = uriString,
                ebookFormat = format,
                ebookDisplayName = displayName,
                ebookChapterIndex = 0,
                ebookPageIndex = 0,
                ebookScrollOffsetPx = 0,
                syncMapPath = null,
                syncOffsetMs = 0L,
                syncModeLabel = null,
                ebookSyncPath = null,
                ebookSyncModeLabel = null,
                transcriptPath = preservedTranscriptPath,
                transcriptModeLabel = preservedTranscriptLabel,
            )
        }
    }

    fun removeAudiobookEbook(bookId: String) {
        app.coordinator.cancelAudiobookSync(onlyBookId = bookId)
        val syncDir = java.io.File(app.filesDir, com.subcolab.android.model.EbookSyncHelpers.AUDIOBOOK_SYNC_DIR_NAME)
        app.privateStateStore.updateAudiobook(bookId) { cur ->
            val migrated = com.subcolab.android.model.EbookSyncHelpers.migrateLegacySyncMapFiles(
                syncDir = syncDir,
                bookId = cur.id,
                legacySyncMapPath = cur.syncMapPath,
            )
            cur.ebookSyncPath?.let { path -> runCatching { java.io.File(path).takeIf { it.exists() }?.delete() } }
            migrated.ebookSyncFile?.let { file -> runCatching { file.takeIf { it.exists() }?.delete() } }
            val preservedTranscriptPath = cur.transcriptPath ?: migrated.transcriptFile?.absolutePath
            val preservedTranscriptLabel = cur.transcriptModeLabel ?: if (preservedTranscriptPath != null) "Whisper Turbo" else null
            cur.clearEbookAndSyncState().copy(
                transcriptPath = preservedTranscriptPath,
                transcriptModeLabel = preservedTranscriptLabel,
            )
        }
    }

    fun startAudiobookSync(
        bookId: String,
        rangeStartMs: Long = 0L,
        rangeDurationMs: Long = 0L,
        jobMode: com.subcolab.android.model.AudiobookSyncJobMode = com.subcolab.android.model.AudiobookSyncJobMode.EBOOK_CTC,
    ) {
        app.coordinator.startAudiobookSync(bookId, rangeStartMs, rangeDurationMs, jobMode)
    }

    fun cancelAudiobookSync() {
        app.coordinator.cancelAudiobookSync()
    }

    fun setTranscriptFontFamily(fontFamily: TranscriptFontFamily) {
        app.privateStateStore.setTranscriptFontFamily(fontFamily)
    }

    fun setTranscriptTextSizeSp(sizeSp: Int) {
        app.privateStateStore.setTranscriptTextSizeSp(sizeSp)
    }

    fun exportTranscriptAsTxt(fileName: String, content: String): SavedMediaResult? {
        return MediaStoreSaver.savePublicDownloadTextFile(app, fileName, content)
    }

    fun writeTranscriptToUri(uri: Uri, content: String): Boolean {
        return runCatching {
            app.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    fun stopMusic() {
        musicController.stopAndClear()
    }

    fun clearMusicNotice() {
        musicController.clearNotice()
    }

    fun createPlaylist(name: String, initialTrackIds: List<String> = emptyList()): AudioPlaylist? {
        return coordinator.createPlaylist(name, initialTrackIds)
    }

    fun renamePlaylist(playlistId: String, newName: String): Boolean {
        return coordinator.renamePlaylist(playlistId, newName)
    }

    fun deletePlaylist(playlistId: String) {
        coordinator.deletePlaylist(playlistId)
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        coordinator.addTrackToPlaylist(playlistId, trackId)
    }

    fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
        coordinator.addTracksToPlaylist(playlistId, trackIds)
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        coordinator.removeTrackFromPlaylist(playlistId, trackId)
    }

    fun downloadVideoForAudioTrack(packId: String?): String? {
        return coordinator.downloadVideoForAudioTrack(
            packId = packId,
            maxHeight = settingsRepo.settings.value.defaultVideoMaxHeight,
        )
    }

    fun moveTrackToPodcasts(track: AudioTrackItem) {
        app.privateStateStore.setTrackPodcast(track, true)
    }

    fun removeTrackFromPodcasts(track: AudioTrackItem) {
        app.privateStateStore.setTrackPodcast(track, false)
    }

    fun setVideoPackPodcast(packId: String, isPodcast: Boolean) {
        app.privateStateStore.setVideoPackPodcast(packId, isPodcast)
    }

    fun isVideoPackPodcast(packId: String): Boolean {
        return app.privateStateStore.isVideoPackPodcast(packId)
    }

    fun moveTrackToDestination(
        track: AudioTrackItem,
        targetTab: com.subcolab.android.model.MoveDestinationTab,
        targetFolderId: String? = null,
    ) {
        app.privateStateStore.moveTrackToDestination(track, targetTab, targetFolderId)
    }

    fun moveVideoPackToDestination(
        packId: String,
        targetTab: com.subcolab.android.model.MoveDestinationTab,
        targetFolderId: String? = null,
    ) {
        app.privateStateStore.moveVideoPackToDestination(packId, targetTab, targetFolderId)
    }

    fun setAudioDownloadDestination(
        dest: com.subcolab.android.model.MediaDownloadDestination,
        folderId: String? = null,
    ) {
        app.privateStateStore.setAudioDownloadDestination(dest, folderId)
    }

    fun setVideoDownloadDestination(
        dest: com.subcolab.android.model.MediaDownloadDestination,
        folderId: String? = null,
    ) {
        app.privateStateStore.setVideoDownloadDestination(dest, folderId)
    }

    fun updateColdLaunchState(
        transform: (com.subcolab.android.model.ColdLaunchUiState) -> com.subcolab.android.model.ColdLaunchUiState,
    ) {
        app.privateStateStore.updateColdLaunchState(transform)
    }

    fun restoreLastPlayingMediaIfIdle() {
        val currentMusic = app.musicController.state.value
        if (currentMusic.currentTrack != null || currentMusic.isPlaying) return
        val saved = app.privateStateStore.libraryPrefs.value.coldLaunchState
        val key = saved.lastMediaItemKey?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val allAudio = audioTracks.value
        val allVideoPods = videoPodcastTracks.value
        val matched = (allAudio + allVideoPods).firstOrNull { track ->
            track.id == key ||
                AppPrivateStateStore.canonicalPodcastFolderKey(track) == key ||
                key in track.matchKeys ||
                (!track.packId.isNullOrBlank() && (track.packId == key || "vpod:${track.packId}" == key))
        } ?: return
        val savedPos = saved.lastMediaPositionMs.takeIf { it > 0L }
            ?: podcastResumeStates.value[matched.id]?.positionMs
            ?: 0L
        val savedDur = maxOf(saved.lastMediaDurationMs, matched.durationMs)
        app.musicController.restorePausedTrack(
            track = matched,
            positionMs = savedPos,
            durationMs = savedDur,
        )
    }

    fun createPodcastFolder(
        name: String,
        initialItemKeys: List<String> = emptyList(),
        parentFolderId: String? = null,
    ): com.subcolab.android.model.PodcastFolder? {
        return app.privateStateStore.createPodcastFolder(name, initialItemKeys, parentFolderId)
    }

    fun renamePodcastFolder(folderId: String, newName: String): Boolean {
        return app.privateStateStore.renamePodcastFolder(folderId, newName)
    }

    fun movePodcastFolder(folderId: String, targetParentId: String?): Boolean {
        return app.privateStateStore.movePodcastFolder(folderId, targetParentId)
    }

    fun deletePodcastFolder(folderId: String) {
        app.privateStateStore.deletePodcastFolder(folderId)
    }

    fun addItemsToPodcastFolder(folderId: String, itemKeys: List<String>) {
        app.privateStateStore.addItemsToPodcastFolder(folderId, itemKeys)
    }

    fun removeItemFromPodcastFolder(folderId: String, itemKey: String) {
        app.privateStateStore.removeItemFromPodcastFolder(folderId, itemKey)
    }

    fun setItemPodcastFolders(itemKey: String, folderIds: Set<String>) {
        app.privateStateStore.setItemPodcastFolders(itemKey, folderIds)
    }

    fun reorderPodcastFolderItems(folderId: String, orderedKeys: List<String>) {
        app.privateStateStore.reorderPodcastFolderItems(folderId, orderedKeys)
    }

    fun createVideoFolder(
        name: String,
        initialItemKeys: List<String> = emptyList(),
        parentFolderId: String? = null,
    ): com.subcolab.android.model.PodcastFolder? {
        return app.privateStateStore.createVideoFolder(name, initialItemKeys, parentFolderId)
    }

    fun renameVideoFolder(folderId: String, newName: String): Boolean {
        return app.privateStateStore.renameVideoFolder(folderId, newName)
    }

    fun moveVideoFolder(folderId: String, targetParentId: String?): Boolean {
        return app.privateStateStore.moveVideoFolder(folderId, targetParentId)
    }

    fun deleteVideoFolder(folderId: String) {
        app.privateStateStore.deleteVideoFolder(folderId)
    }

    fun addItemsToVideoFolder(folderId: String, itemKeys: List<String>) {
        app.privateStateStore.addItemsToVideoFolder(folderId, itemKeys)
    }

    fun removeItemFromVideoFolder(folderId: String, itemKey: String) {
        app.privateStateStore.removeItemFromVideoFolder(folderId, itemKey)
    }

    fun setItemVideoFolders(itemKey: String, folderIds: Set<String>) {
        app.privateStateStore.setItemVideoFolders(itemKey, folderIds)
    }

    fun exportLibraryLayoutBackupToUri(uri: Uri): Boolean {
        return runCatching {
            val uploadDates = coordinator.collectVideoUploadDates()
            val playlists = coordinator.collectBackupPlaylists()
            val itemHints = coordinator.collectPortableItemHints(audioTracks.value)
            val uiPrefs = LibraryLayoutBackupCodec.extractUiPreferences(
                settings = settingsRepo.settings.value,
                prefs = app.privateStateStore.libraryPrefs.value,
            )
            val payload = app.privateStateStore.exportLayoutBackupJson(
                videoUploadDates = uploadDates,
                appVersionName = BuildConfig.VERSION_NAME,
                playlists = playlists,
                uiPreferences = uiPrefs,
                itemHints = itemHints,
            )
            app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return false
            true
        }.getOrElse { err ->
            AppLogger.w("MainViewModel", "Failed exporting app snapshot backup: ${err.message}")
            false
        }
    }

    fun importLibraryLayoutBackupFromUri(uri: Uri, replaceExisting: Boolean): Result<String> {
        val raw = runCatching {
            app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return Result.failure(IllegalArgumentException("Could not open selected backup file."))
        }.getOrElse { err ->
            return Result.failure(IllegalArgumentException("Could not read backup file: ${err.message}"))
        }
        // Validate strictly BEFORE mutating any state (zero data loss on malformed/corrupted files).
        val parsed = LibraryLayoutBackupCodec.parseValidated(raw).getOrElse { err ->
            return Result.failure(err)
        }
        val liveHints = coordinator.collectPortableItemHints(audioTracks.value).values.toList()
        val keyRemap = LibraryLayoutBackupCodec.buildRelinkKeyMap(parsed.itemHints, liveHints)
        val imported = app.privateStateStore.importLayoutBackupJson(
            rawJson = raw,
            replaceExisting = replaceExisting,
            keyRemap = keyRemap,
            preParsedBackup = parsed,
        ).getOrElse { err ->
            return Result.failure(err)
        }
        val (backup, summary) = imported
        coordinator.applyRestoredVideoUploadDates(backup.videoUploadDates, replaceExisting, keyRemap)
        coordinator.restoreBackupPlaylists(backup.playlists, replaceExisting, keyRemap)
        settingsRepo.update { current ->
            LibraryLayoutBackupCodec.applyUiPreferencesToAppSettings(current, backup.uiPreferences)
        }
        return Result.success(summary.toUserMessage())
    }

    fun saveVideoPodcastResume(packId: String, positionMs: Long, durationMs: Long) {
        if (!app.privateStateStore.isVideoPackPodcast(packId)) return
        val keys = AppPrivateStateStore.buildVideoPackMatchKeys(packId)
        app.privateStateStore.savePodcastResume(keys, positionMs, durationMs)
    }

    fun getVideoPodcastResumePositionMs(packId: String?): Long {
        val clean = packId?.trim()?.takeIf { it.isNotEmpty() } ?: return 0L
        if (!app.privateStateStore.isVideoPackPodcast(clean)) return 0L
        val resume = app.privateStateStore.getPodcastResume(AppPrivateStateStore.buildVideoPackMatchKeys(clean))
            ?: return 0L
        if (resume.completed) return 0L
        return AppPrivateStateStore.resolveValidResumePositionMs(resume.positionMs, resume.durationMs)
    }

    fun removeTrackFromRecent(track: AudioTrackItem) {
        app.privateStateStore.removeTrackFromRecent(track)
    }

    fun markPodcastAsPlayed(track: AudioTrackItem) {
        val keys = if (track.isVideo && !track.packId.isNullOrBlank()) {
            AppPrivateStateStore.buildVideoPackMatchKeys(track.packId)
        } else {
            track.matchKeys.ifEmpty { AppPrivateStateStore.buildTrackMatchKeys(track) }
        }
        val activeState = musicController.state.value
        val cur = activeState.currentTrack
        val isActiveTrack = !track.isVideo && cur != null && (cur.id == track.id || cur.uriString == track.uriString)
        val dur = if (isActiveTrack) maxOf(activeState.durationMs, track.durationMs) else track.durationMs
        app.privateStateStore.markPodcastCompleted(keys, dur)
        if (isActiveTrack && !activeState.isPlaying) {
            musicController.seekTo(0L)
        }
    }

    fun resetPodcastProgress(track: AudioTrackItem) {
        val keys = if (track.isVideo && !track.packId.isNullOrBlank()) {
            AppPrivateStateStore.buildVideoPackMatchKeys(track.packId)
        } else {
            track.matchKeys.ifEmpty { AppPrivateStateStore.buildTrackMatchKeys(track) }
        }
        app.privateStateStore.resetPodcastProgress(keys)
        val activeState = musicController.state.value
        val cur = activeState.currentTrack
        if (!track.isVideo && cur != null && (cur.id == track.id || cur.uriString == track.uriString)) {
            musicController.seekTo(0L)
        }
    }

    fun hideAudioTrack(track: AudioTrackItem) {
        app.privateStateStore.hideAudioTrack(track)
        musicController.removeHiddenTrackMatching(AppPrivateStateStore.buildTrackMatchKeys(track))
    }

    fun dismissBannerEvent(eventId: String?) {
        app.privateStateStore.dismissBannerEvent(eventId)
    }

    suspend fun importLocalOrSharedAudioUri(uri: Uri): AudioTrackItem? = withContext(Dispatchers.IO) {
        coordinator.importSharedOrLocalAudioTrack(uri)?.also {
            withContext(Dispatchers.Main) { rescanAudioLibrary() }
        }
    }

    private val _trackLyricsStates = MutableStateFlow<Map<String, TrackLyricsState>>(emptyMap())
    val trackLyricsStates: StateFlow<Map<String, TrackLyricsState>> = _trackLyricsStates.asStateFlow()
    private val whisperJobs = ConcurrentHashMap<String, Job>()
    private val whisperSeq = AtomicLong(0L)
    private val activeWhisperTokens = ConcurrentHashMap<String, Long>()
    private val enrichJobs = ConcurrentHashMap<String, Job>()
    private val enrichSeq = AtomicLong(0L)
    private val activeEnrichTokens = ConcurrentHashMap<String, Long>()
    private val searchJobs = ConcurrentHashMap<String, Job>()
    private val searchSeq = AtomicLong(0L)
    private val activeSearchTokens = ConcurrentHashMap<String, Long>()

    suspend fun loadLyricsForTrack(track: AudioTrackItem): List<LyricsLine> = withContext(Dispatchers.IO) {
        val loaded = LyricsResolver.loadTrackLyrics(app, track)
        if (loaded.hasAnyLyrics) {
            return@withContext loaded.currentLines
        }
        val path = track.lyricsPath ?: return@withContext emptyList()
        SubtitleManager.loadLyricsFromFile(File(path))
    }

    suspend fun resolveLyricsQuery(track: AudioTrackItem): ExtractedTrackQuery = withContext(Dispatchers.IO) {
        LyricsResolver.resolveQueryMetadata(app, track)
    }

    fun loadTrackLyricsState(track: AudioTrackItem, forceReload: Boolean = false) {
        val existing = _trackLyricsStates.value[track.id]
        if (!forceReload && existing != null && (existing.hasAnyLyrics || existing.isSearchingOnline || existing.isGeneratingWhisper)) {
            return
        }
        viewModelScope.launch {
            _trackLyricsStates.update { map ->
                val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                map + (track.id to cur.copy(isLoading = true, errorMessage = null))
            }
            val loaded = LyricsResolver.loadTrackLyrics(app, track)
            _trackLyricsStates.update { map ->
                val cur = map[track.id]
                val preservedNotFound = if (loaded.hasAnyLyrics) false else (cur?.notFoundOnline ?: false)
                map + (
                    track.id to loaded.copy(
                        isLoading = false,
                        notFoundOnline = preservedNotFound,
                        isSearchingOnline = cur?.isSearchingOnline ?: false,
                        isGeneratingWhisper = cur?.isGeneratingWhisper ?: false,
                        whisperStatusText = cur?.whisperStatusText,
                        isEnrichingLyrics = cur?.isEnrichingLyrics ?: false,
                        enrichStatusText = cur?.enrichStatusText,
                    )
                )
            }
        }
    }

    fun searchLyricsOnline(
        track: AudioTrackItem,
        titleQuery: String? = null,
        artistQuery: String? = null,
    ) {
        searchJobs.remove(track.id)?.cancel()
        val token = searchSeq.incrementAndGet()
        activeSearchTokens[track.id] = token
        val job = viewModelScope.launch {
            try {
                _trackLyricsStates.update { map ->
                    if (activeSearchTokens[track.id] != token) return@update map
                    val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                    map + (track.id to cur.copy(isSearchingOnline = true, notFoundOnline = false, errorMessage = null))
                }
                val result = runCatching {
                    LyricsResolver.searchLyricsOnline(
                        context = app,
                        track = track,
                        overrideTitle = titleQuery,
                        overrideArtist = artistQuery,
                    )
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                }.getOrNull()
                if (activeSearchTokens[track.id] != token) return@launch
                if (result != null && result.found && (!result.syncedLrc.isNullOrBlank() || result.plainLyrics.isNotBlank())) {
                    val syncedLines = result.syncedLrc
                        ?.let { LyricsResolver.parseLrcTimestampsToLyricsLines(it) }
                        ?.takeIf { it.isNotEmpty() }
                    val lines = syncedLines ?: SubtitleManager.parsePlainTextToLyricsLines(result.plainLyrics)
                    _trackLyricsStates.update { map ->
                        if (activeSearchTokens[track.id] != token) return@update map
                        val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                        map + (
                            track.id to cur.copy(
                                isSearchingOnline = false,
                                isLoading = false,
                                notFoundOnline = false,
                                errorMessage = null,
                                sourceLabel = result.sourceLabel ?: "Online Lyrics (Cached)",
                                activeVariant = LyricsVariant.ORIGINAL,
                                variantLines = mapOf(LyricsVariant.ORIGINAL to lines),
                            )
                        )
                    }
                } else {
                    _trackLyricsStates.update { map ->
                        if (activeSearchTokens[track.id] != token) return@update map
                        val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                        map + (track.id to cur.copy(isSearchingOnline = false, notFoundOnline = true))
                    }
                }
            } catch (_: CancellationException) {
                _trackLyricsStates.update { map ->
                    val cur = map[track.id] ?: return@update map
                    map + (track.id to cur.copy(isSearchingOnline = false))
                }
            } finally {
                activeSearchTokens.remove(track.id, token)
                searchJobs.remove(track.id)
            }
        }
        searchJobs[track.id] = job
    }

    fun setActiveLyricsVariant(trackId: String, variant: LyricsVariant) {
        _trackLyricsStates.update { map ->
            val cur = map[trackId] ?: return@update map
            if (!cur.variantLines.containsKey(variant)) return@update map
            map + (trackId to cur.copy(activeVariant = variant))
        }
    }

    fun generateWhisperLyrics(track: AudioTrackItem) {
        if (_trackLyricsStates.value[track.id]?.isGeneratingWhisper == true) return
        whisperJobs.remove(track.id)?.cancel()
        val token = whisperSeq.incrementAndGet()
        activeWhisperTokens[track.id] = token
        val job = viewModelScope.launch {
            try {
                _trackLyricsStates.update { map ->
                    if (activeWhisperTokens[track.id] != token) return@update map
                    val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                    map + (
                        track.id to cur.copy(
                            isGeneratingWhisper = true,
                            errorMessage = null,
                            whisperStatusText = "Preparing AI lyrics...",
                        )
                    )
                }
                val result = coordinator.generateWhisperLyricsForTrack(track) { statusMsg ->
                    if (activeWhisperTokens[track.id] != token) return@generateWhisperLyricsForTrack
                    _trackLyricsStates.update { map ->
                        if (activeWhisperTokens[track.id] != token) return@update map
                        val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                        map + (track.id to cur.copy(isGeneratingWhisper = true, whisperStatusText = statusMsg))
                    }
                }
                if (activeWhisperTokens[track.id] != token) return@launch
                result.onSuccess { generated ->
                    _trackLyricsStates.update { map ->
                        if (activeWhisperTokens[track.id] != token) return@update map
                        map + (track.id to generated.copy(isGeneratingWhisper = false, notFoundOnline = false, whisperStatusText = null))
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    _trackLyricsStates.update { map ->
                        if (activeWhisperTokens[track.id] != token) return@update map
                        val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                        map + (
                            track.id to cur.copy(
                                isGeneratingWhisper = false,
                                whisperStatusText = null,
                                errorMessage = err.message ?: "AI lyrics generation failed.",
                            )
                        )
                    }
                }
            } catch (_: CancellationException) {
                _trackLyricsStates.update { map ->
                    val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                    map + (
                        track.id to cur.copy(
                            isGeneratingWhisper = false,
                            whisperStatusText = null,
                            errorMessage = null,
                        )
                    )
                }
            } finally {
                activeWhisperTokens.remove(track.id, token)
                whisperJobs.remove(track.id)
            }
        }
        whisperJobs[track.id] = job
    }

    private val videoTrackProbeCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private fun hasActualVideoTrackForPack(pack: SavedPack): Boolean {
        val candidateKey = pack.internalVideoPath?.takeIf { it.isNotBlank() }
            ?: pack.mp4UriString?.takeIf { it.isNotBlank() }
            ?: pack.sourceUrl.takeIf { it.isNotBlank() }
            ?: return false
        videoTrackProbeCache[candidateKey]?.let { return it }

        // Remote/non-local downloaded packs with positive resolution are genuine video tracks.
        if (!pack.isLocalVideo && pack.videoResolution > 0 && pack.hasVideo) {
            videoTrackProbeCache[candidateKey] = true
            return true
        }
        val probed: Boolean? = runCatching {
            val extractor = android.media.MediaExtractor()
            try {
                val localPath = pack.internalVideoPath?.takeIf { it.isNotBlank() && java.io.File(it).exists() }
                if (localPath != null) {
                    extractor.setDataSource(localPath)
                } else {
                    val uriStr = pack.mp4UriString?.takeIf { it.isNotBlank() } ?: pack.sourceUrl
                    extractor.setDataSource(app, android.net.Uri.parse(uriStr), null)
                }
                var foundVideo = false
                for (i in 0 until extractor.trackCount) {
                    val mime = extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/", ignoreCase = true)) {
                        foundVideo = true
                        break
                    }
                }
                foundVideo
            } finally {
                runCatching { extractor.release() }
            }
        }.getOrNull()

        val result = com.subcolab.android.model.PodcastVideoBadgeHelper.isActualVideoTrack(
            hasVideoTrack = probed,
            isVideoFlag = pack.hasVideo,
            videoResolution = pack.videoResolution,
            ext = pack.internalVideoPath?.substringAfterLast('.', ""),
        )
        videoTrackProbeCache[candidateKey] = result
        return result
    }

    fun generatePodcastTurboTranscript(track: AudioTrackItem) {
        if (_trackLyricsStates.value[track.id]?.isGeneratingWhisper == true) return
        whisperJobs.remove(track.id)?.cancel()
        val token = whisperSeq.incrementAndGet()
        activeWhisperTokens[track.id] = token
        val job = viewModelScope.launch {
            try {
                _trackLyricsStates.update { map ->
                    if (activeWhisperTokens[track.id] != token) return@update map
                    val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                    map + (
                        track.id to cur.copy(
                            isGeneratingWhisper = true,
                            errorMessage = null,
                            whisperStatusText = "Preparing compressed speech audio…",
                        )
                    )
                }
                val result = coordinator.generatePodcastTurboTranscript(track) { statusMsg ->
                    if (activeWhisperTokens[track.id] != token) return@generatePodcastTurboTranscript
                    _trackLyricsStates.update { map ->
                        if (activeWhisperTokens[track.id] != token) return@update map
                        val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                        map + (track.id to cur.copy(isGeneratingWhisper = true, whisperStatusText = statusMsg))
                    }
                }
                if (activeWhisperTokens[track.id] != token) return@launch
                result.onSuccess { generated ->
                    _trackLyricsStates.update { map ->
                        if (activeWhisperTokens[track.id] != token) return@update map
                        map + (track.id to generated.copy(isGeneratingWhisper = false, notFoundOnline = false, whisperStatusText = null))
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    _trackLyricsStates.update { map ->
                        if (activeWhisperTokens[track.id] != token) return@update map
                        val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                        map + (
                            track.id to cur.copy(
                                isGeneratingWhisper = false,
                                whisperStatusText = null,
                                errorMessage = err.message ?: "Colab Turbo transcript failed.",
                            )
                        )
                    }
                }
            } catch (_: CancellationException) {
                _trackLyricsStates.update { map ->
                    val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                    map + (
                        track.id to cur.copy(
                            isGeneratingWhisper = false,
                            whisperStatusText = null,
                            errorMessage = null,
                        )
                    )
                }
            } finally {
                activeWhisperTokens.remove(track.id, token)
                whisperJobs.remove(track.id)
            }
        }
        whisperJobs[track.id] = job
    }

    fun closeColabRuntimeManually() {
        coordinator.closeColabRuntimeManually()
    }

    fun stopWhisperLyrics(trackId: String) {
        activeWhisperTokens.remove(trackId)
        activeEnrichTokens.remove(trackId)
        activeSearchTokens.remove(trackId)
        whisperJobs.remove(trackId)?.cancel()
        enrichJobs.remove(trackId)?.cancel()
        searchJobs.remove(trackId)?.cancel()
        _trackLyricsStates.update { map ->
            val cur = map[trackId] ?: return@update map
            map + (
                trackId to cur.copy(
                    isGeneratingWhisper = false,
                    whisperStatusText = null,
                    isEnrichingLyrics = false,
                    enrichStatusText = null,
                    isSearchingOnline = false,
                    errorMessage = null,
                )
            )
        }
        viewModelScope.launch {
            coordinator.cancelWhisperLyrics()
        }
    }

    fun deleteTrackLyrics(track: AudioTrackItem) {
        activeWhisperTokens.remove(track.id)
        activeEnrichTokens.remove(track.id)
        activeSearchTokens.remove(track.id)
        whisperJobs.remove(track.id)?.cancel()
        enrichJobs.remove(track.id)?.cancel()
        searchJobs.remove(track.id)?.cancel()
        viewModelScope.launch {
            coordinator.cancelWhisperLyrics()
            val cleared = LyricsResolver.deleteTrackLyrics(app, track)
            _trackLyricsStates.update { map ->
                map + (track.id to cleared)
            }
        }
    }

    fun addTranslationAndTransliterationToLyrics(track: AudioTrackItem) {
        val curState = _trackLyricsStates.value[track.id] ?: return
        if (curState.isEnrichingLyrics || curState.isGeneratingWhisper) return
        val baseLines = curState.variantLines[LyricsVariant.ORIGINAL]?.takeIf { it.isNotEmpty() }
            ?: curState.currentLines
        if (baseLines.isEmpty()) return

        enrichJobs.remove(track.id)?.cancel()
        val token = enrichSeq.incrementAndGet()
        activeEnrichTokens[track.id] = token
        val job = viewModelScope.launch {
            try {
                _trackLyricsStates.update { map ->
                    if (activeEnrichTokens[track.id] != token) return@update map
                    val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                    map + (
                        track.id to cur.copy(
                            isEnrichingLyrics = true,
                            enrichStatusText = "Translating & transliterating lyrics...",
                            errorMessage = null,
                        )
                    )
                }
                val res = coordinator.enrichExistingLyricsForTrack(
                    track = track,
                    originalLines = baseLines,
                    onProgress = { msg ->
                        if (activeEnrichTokens[track.id] != token) return@enrichExistingLyricsForTrack
                        _trackLyricsStates.update { map ->
                            if (activeEnrichTokens[track.id] != token) return@update map
                            val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                            map + (track.id to cur.copy(isEnrichingLyrics = true, enrichStatusText = msg))
                        }
                    },
                )
                if (activeEnrichTokens[track.id] != token) return@launch
                res.onSuccess { enrichedState ->
                    _trackLyricsStates.update { map ->
                        if (activeEnrichTokens[track.id] != token) return@update map
                        map + (
                            track.id to enrichedState.copy(
                                isEnrichingLyrics = false,
                                enrichStatusText = null,
                                errorMessage = null,
                            )
                        )
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    _trackLyricsStates.update { map ->
                        if (activeEnrichTokens[track.id] != token) return@update map
                        val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                        map + (
                            track.id to cur.copy(
                                isEnrichingLyrics = false,
                                enrichStatusText = null,
                                errorMessage = err.message ?: "Failed to translate lyrics.",
                            )
                        )
                    }
                }
            } catch (_: CancellationException) {
                _trackLyricsStates.update { map ->
                    val cur = map[track.id] ?: TrackLyricsState(trackId = track.id)
                    map + (
                        track.id to cur.copy(
                            isEnrichingLyrics = false,
                            enrichStatusText = null,
                            errorMessage = null,
                        )
                    )
                }
            } finally {
                activeEnrichTokens.remove(track.id, token)
                enrichJobs.remove(track.id)
            }
        }
        enrichJobs[track.id] = job
    }

    fun addCustomAudioFolder(treeUri: Uri) {
        val uriStr = treeUri.toString()
        val displayName = AudioLibraryScanner.resolveTreeFolderDisplayName(treeUri)
        settingsRepo.update { cur ->
            if (cur.customAudioFolders.any { it.treeUriString == uriStr }) {
                cur
            } else {
                cur.copy(
                    customAudioFolders = cur.customAudioFolders + SavedAudioFolder(
                        treeUriString = uriStr,
                        displayName = displayName,
                    ),
                )
            }
        }
        rescanAudioLibrary()
    }

    fun removeCustomAudioFolder(treeUriString: String) {
        settingsRepo.update { cur ->
            cur.copy(
                customAudioFolders = cur.customAudioFolders.filterNot { it.treeUriString == treeUriString },
            )
        }
        rescanAudioLibrary()
    }

    fun rescanAudioLibrary() {
        _audioScanStatus.value = AudioScanStatus(
            isScanning = true,
            message = "Scanning audio folders...",
            trackCount = _audioScanStatus.value.trackCount,
        )
        audioRescanSignal.value++
    }

    suspend fun retryPlayback(): Pair<String, String?>? {
        return coordinator.retryPlayerStream()
    }

    fun prepareNewLink() {
        formatProbeJob?.cancel()
        _formatProbeState.value = FormatProbeUiState.Idle
        _urlInput.value = ""
        _selectedLocalVideoUri.value = null
        _selectedLocalVideoName.value = null
    }

    fun cancelCurrentJob() {
        coordinator.cancelCurrentJob()
    }

    fun skipCurrentDownload() {
        coordinator.skipCurrentDownload()
    }

    fun cancelAllJobs() {
        coordinator.cancelAllJobs()
    }

    fun clearCancelledAndErrorPacks() {
        coordinator.clearCancelledAndErrorPacks()
    }

    fun stopT4Gpu() {
        coordinator.stopT4Gpu()
    }

    fun dismissReadyPrompt() {
        coordinator.dismissReadyPrompt()
    }

    fun onPlayerOpened(context: Context) {
        coordinator.focusActiveJobInPlayer()
        SubcolabForegroundService.cancelReadyNotification(context)
    }

    fun setPlayerScreenOpen(open: Boolean) {
        coordinator.setPlayerScreenOpen(open)
    }

    fun removeQueuedJob(queueId: String) {
        coordinator.removeQueuedJob(queueId)
    }

    fun switchToQueuedOffer(context: Context, queueId: String): Boolean {
        SubcolabForegroundService.cancelQueuedNotification(context, queueId)
        return coordinator.switchToQueuedOffer(queueId)
    }

    fun cancelQueuedOffer(context: Context, queueId: String) {
        SubcolabForegroundService.cancelQueuedNotification(context, queueId)
        coordinator.cancelQueuedReadyOffer(queueId)
    }

    fun dismissQuickTips() {
        settingsRepo.update { it.copy(quickTipsDismissed = true) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val prevDefaultLang = settingsRepo.settings.value.defaultSourceLang
        settingsRepo.update(transform)
        val nextDefaultLang = settingsRepo.settings.value.defaultSourceLang
        if (!nextDefaultLang.equals(prevDefaultLang, ignoreCase = true) && !coordinator.hasActiveJob()) {
            if (_selectedLang.value.equals(prevDefaultLang, ignoreCase = true) || _selectedLang.value.isBlank()) {
                _selectedLang.value = nextDefaultLang.ifBlank { "auto" }
            }
        }
    }

    fun restoreHiddenAudioTracks(): Int {
        return app.privateStateStore.unhideAllAudioTracks()
    }

    fun restoreQuickTipsAndBanners() {
        settingsRepo.update { it.copy(quickTipsDismissed = false) }
        app.privateStateStore.clearDismissedBanners()
    }

    fun signInWithLoopback(activityContext: Context) {
        viewModelScope.launch {
            val s = settingsRepo.settings.value
            authManager.signInWithLoopback(
                activityContext = activityContext,
                customClientId = s.customOauthClientId,
                customClientSecret = s.customOauthClientSecret,
            )
        }
    }

    fun launchCopyPasteAuth(activityContext: Context) {
        val s = settingsRepo.settings.value
        authManager.launchCopyPasteFlow(
            activityContext = activityContext,
            customClientId = s.customOauthClientId,
            customClientSecret = s.customOauthClientSecret,
        )
    }

    fun completeCopyPasteAuth(code: String) {
        viewModelScope.launch {
            authManager.completeCopyPasteFlow(code)
        }
    }

    fun dismissCopyPasteAuth() {
        authManager.dismissCopyPastePrompt()
    }

    fun signOut() {
        authManager.signOut()
        app.colabClient.clearLocalSession()
        coordinator.resetGpuWarmState()
    }

    fun importCookies(uri: Uri): Boolean = settingsRepo.importCookiesUri(uri)

    fun clearCookies() = settingsRepo.clearCookies()

    fun setCleanAudio(enabled: Boolean) {
        settingsRepo.update { it.copy(cleanAudio = enabled) }
    }

    fun setUseCustomTunnel(enabled: Boolean) {
        settingsRepo.update { it.copy(useCustomTunnel = enabled) }
    }

    fun setCustomTunnelConfig(url: String, token: String) {
        settingsRepo.update { it.copy(customTunnelUrl = url.trim(), customTunnelToken = token.trim()) }
    }

    fun setCustomOauthConfig(clientId: String, clientSecret: String) {
        settingsRepo.update {
            it.copy(
                customOauthClientId = clientId.trim(),
                customOauthClientSecret = clientSecret.trim(),
            )
        }
    }

    fun setSubtitleFontSize(size: Int) {
        settingsRepo.update { it.copy(subtitleFontSize = size.coerceIn(28, 72)) }
    }

    fun setSubtitleDelaySec(delaySec: Float) {
        settingsRepo.update { it.copy(subtitleDelaySec = delaySec.coerceIn(-15f, 15f)) }
    }

    fun setSubtitleBorderSize(borderSize: Int) {
        settingsRepo.update { it.copy(subtitleBorderSize = borderSize.coerceIn(0, 6)) }
    }

    fun setSubtitleBoxEnabled(enabled: Boolean) {
        settingsRepo.update { it.copy(subtitleBoxEnabled = enabled) }
    }

    fun setModelId(modelId: String) {
        val custom = customModels.value
        val unlocked = settingsRepo.settings.value.whisperJavUnlocked
        val normAsr = AiModelCatalog.normalizeAsrModelId(modelId, custom, includeWhisperJav = unlocked)
        settingsRepo.update {
            it.copy(
                modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(normAsr)),
                transcribeModelId = normAsr,
            )
        }
    }

    fun setTranscribeModel(modelId: String) {
        val custom = customModels.value
        val unlocked = settingsRepo.settings.value.whisperJavUnlocked
        val normAsr = AiModelCatalog.normalizeAsrModelId(modelId, custom, includeWhisperJav = unlocked)
        settingsRepo.update { cur ->
            val nextStrict = if (AiModelCatalog.isGeminiAsr(normAsr, custom)) false else cur.strictUncensoredLocal
            cur.copy(
                transcribeModelId = normAsr,
                modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(normAsr)),
                strictUncensoredLocal = nextStrict,
            )
        }
    }

    fun setTranslateModel(modelId: String) {
        val custom = customModels.value
        val normTrans = AiModelCatalog.normalizeTranslateModelId(modelId, custom)
        settingsRepo.update { cur ->
            val nextStrict = if (AiModelCatalog.isGeminiTranslate(normTrans, custom)) false else cur.strictUncensoredLocal
            cur.copy(
                translateModelId = normTrans,
                strictUncensoredLocal = nextStrict,
            )
        }
    }

    fun setAllowCloudFallbackForLocalModels(enabled: Boolean) {
        settingsRepo.update { it.copy(allowCloudFallbackForLocalModels = enabled) }
    }

    fun setStrictUncensoredLocal(enabled: Boolean) {
        settingsRepo.update { it.copy(strictUncensoredLocal = enabled) }
    }

    fun resolveHuggingFaceModel(
        rawRepoOrUrl: String,
        preferredRole: ModelRole,
        onComplete: (Result<ColabModelRecipe>) -> Unit,
    ) {
        viewModelScope.launch {
            val res = HuggingFaceModelResolver.resolveFromInput(
                rawRepoOrUrl = rawRepoOrUrl,
                preferredRole = preferredRole,
                geminiApiKey = settingsRepo.getGeminiApiKey(),
                geminiRegistry = app.geminiModelRegistry,
            )
            onComplete(res)
        }
    }

    fun saveCustomModelRecipe(recipe: ColabModelRecipe, setAsDefault: Boolean) {
        if (recipe.id.equals(AiModelCatalog.WHISPER_JAV_ID, ignoreCase = true)) {
            val resolvedVer = recipe.version.trim().ifBlank { AiModelCatalog.DEFAULT_WHISPERJAV_VERSION }
            settingsRepo.update {
                it.copy(
                    whisperJavUnlocked = true,
                    whisperJavVersion = resolvedVer,
                )
            }
            if (setAsDefault) {
                setTranscribeModel(AiModelCatalog.WHISPER_JAV_ID)
            }
            return
        }
        app.privateStateStore.upsertCustomModelRecipe(recipe)
        if (setAsDefault) {
            if (recipe.role == ModelRole.TRANSCRIBE) {
                setTranscribeModel(recipe.id)
            } else {
                setTranslateModel(recipe.id)
            }
        }
    }

    fun deleteCustomModelRecipe(modelId: String): Boolean {
        val deleted = app.privateStateStore.deleteCustomModelRecipe(modelId)
        if (deleted) {
            settingsRepo.update { cur ->
                val nextAsr = if (cur.transcribeModelId.equals(modelId, ignoreCase = true)) {
                    AiModelCatalog.DEFAULT_ASR_ID
                } else cur.transcribeModelId
                val nextTrans = if (cur.translateModelId.equals(modelId, ignoreCase = true)) {
                    AiModelCatalog.DEFAULT_TRANSLATE_ID
                } else cur.translateModelId
                cur.copy(
                    transcribeModelId = nextAsr,
                    translateModelId = nextTrans,
                    modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(nextAsr)),
                )
            }
        }
        return deleted
    }

    fun clearAllCustomModels(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        val removed = app.privateStateStore.clearAllCustomModelRecipes()
        settingsRepo.update { cur ->
            val nextAsr = AiModelCatalog.normalizeAsrModelId(
                cur.transcribeModelId,
                emptyList(),
                includeWhisperJav = cur.whisperJavUnlocked,
            )
            val nextTrans = AiModelCatalog.normalizeTranslateModelId(cur.translateModelId, emptyList())
            cur.copy(
                transcribeModelId = nextAsr,
                translateModelId = nextTrans,
                modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(nextAsr)),
            )
        }
        val msg = if (removed > 0) {
            "Removed $removed saved custom model${if (removed == 1) "" else "s"} (built-in protected models kept)."
        } else {
            "No custom models saved to remove."
        }
        AppLogger.i("Models", msg)
        onComplete(true, msg)
    }

    fun clearCachedColabModels(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            val res = app.colabClient.clearColabModelCaches()
            res.onSuccess { msg ->
                onComplete(true, msg)
            }.onFailure { err ->
                val msg = "Colab cache cleanup failed: ${err.message ?: err::class.simpleName}"
                AppLogger.w("Models", msg, err)
                onComplete(false, msg)
            }
        }
    }

    fun checkAndUpdateAllModels(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            val notes = mutableListOf<String>()
            var anyError = false

            // 1. Refresh Gemini models if API key exists
            val geminiKey = settingsRepo.getGeminiApiKey()
            if (!geminiKey.isNullOrBlank()) {
                val gemRes = app.geminiModelRegistry.refreshCatalog(geminiKey, force = true)
                gemRes.onSuccess { cache ->
                    notes.add("Gemini: ${cache.models.size} models")
                }.onFailure { err ->
                    anyError = true
                    notes.add("Gemini: ${err.message ?: "sync failed"}")
                }
            }

            // 1b. Refresh latest WhisperJAV release tag if unlocked
            if (settingsRepo.settings.value.whisperJavUnlocked) {
                runCatching { HuggingFaceModelResolver.fetchLatestWhisperJavVersion() }
                    .onSuccess { latestVer ->
                        settingsRepo.update { it.copy(whisperJavVersion = latestVer) }
                        notes.add("WhisperJAV: v${latestVer.removePrefix("v")}")
                    }
            }

            // 2. Re-resolve saved custom HuggingFace/GitHub models for updated adapter/translation capabilities
            val savedCustom = app.privateStateStore.customModels.value
            if (savedCustom.isNotEmpty()) {
                var refreshedCount = 0
                for (recipe in savedCustom) {
                    val res = HuggingFaceModelResolver.resolveFromInput(
                        rawRepoOrUrl = recipe.repoId,
                        preferredRole = recipe.role,
                        geminiApiKey = geminiKey,
                        geminiRegistry = app.geminiModelRegistry,
                    )
                    res.onSuccess { updated ->
                        app.privateStateStore.upsertCustomModelRecipe(
                            updated.copy(id = recipe.id, repoId = recipe.repoId),
                        )
                        refreshedCount++
                    }
                }
                notes.add("Custom models updated: $refreshedCount/${savedCustom.size}")
            }

            // 3. Upgrade active Colab runtime ML packages (if T4 session is connected)
            val colabRes = app.colabClient.upgradeColabRuntimePackages()
            colabRes.onSuccess { msg ->
                notes.add(msg)
            }.onFailure { err ->
                anyError = true
                notes.add("Colab update: ${err.message ?: "failed"}")
            }

            // 4. Refresh local yt-dlp if idle
            if (!coordinator.hasActiveJob()) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            com.yausername.youtubedl_android.YoutubeDL.getInstance()
                                .updateYoutubeDL(app, com.yausername.youtubedl_android.YoutubeDL.UpdateChannel._STABLE)
                        }.recoverCatching {
                            com.yausername.youtubedl_android.YoutubeDL.getInstance()
                                .updateYoutubeDL(app, com.yausername.youtubedl_android.YoutubeDL.UpdateChannel._NIGHTLY)
                        }.getOrNull()
                    }
                }.onSuccess { status ->
                    notes.add("yt-dlp: ${status?.name?.lowercase() ?: "checked"}")
                }
            }

            val summary = notes.joinToString(" • ").ifBlank { "All models and runtimes are up to date." }
            AppLogger.i("Models", "Model update check: $summary")
            onComplete(!anyError, summary)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        settingsRepo.update { it.copy(themeMode = mode) }
    }

    fun setAudioQualityPreference(pref: AudioQualityPreference) {
        settingsRepo.update { it.copy(audioQualityPreference = pref) }
    }

    fun setFloatingBarOpacity(opacity: Float) {
        settingsRepo.update { it.copy(floatingBarOpacity = opacity.coerceIn(0.25f, 1.0f)) }
    }

    fun saveGeminiApiKey(rawKey: String) {
        val clean = rawKey.trim()
        settingsRepo.saveGeminiApiKey(clean)
        if (clean.isNotEmpty()) {
            viewModelScope.launch {
                app.geminiModelRegistry.refreshCatalog(clean, force = true)
            }
        }
    }

    fun clearGeminiApiKey() {
        settingsRepo.clearGeminiApiKey()
    }

    fun refreshGeminiModelsNow(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        val key = settingsRepo.getGeminiApiKey()
        if (key.isNullOrBlank()) {
            onComplete(false, "Save your Google AI Studio API key first.")
            return
        }
        viewModelScope.launch {
            val res = app.geminiModelRegistry.refreshCatalog(key, force = true)
            res.onSuccess { cache ->
                onComplete(true, "Synced ${cache.models.size} Gemini models.")
            }.onFailure { err ->
                onComplete(false, err.message ?: "Model sync failed.")
            }
        }
    }

    fun setProcessingEngine(engine: ProcessingEngine) {
        settingsRepo.update { it.copy(processingEngine = engine) }
    }

    fun setSubtitleQualityMode(mode: SubtitleQualityMode) {
        settingsRepo.update { it.copy(subtitleQualityMode = mode) }
    }

    fun setPreferColabOver10Min(enabled: Boolean) {
        settingsRepo.update { it.copy(preferColabOver10Min = enabled) }
    }

    fun setPreferColabThresholdMin(minutes: Int) {
        settingsRepo.update { it.copy(preferColabThresholdMin = minutes.coerceIn(1, 1440)) }
    }

    fun setRaceWhenColabWarm(enabled: Boolean) {
        settingsRepo.update { it.copy(raceWhenColabWarm = enabled) }
    }

    fun clearLastCrash() {
        AppLogger.clearLastCrash()
    }

    fun clearDebugLogs() {
        AppLogger.clearLogs()
    }

    fun buildFullLogReport(): String = AppLogger.buildFullReport()

    fun exportLogsAsTxt(): SavedMediaResult? {
        val report = AppLogger.buildFullReport()
        val fileName = AppLogger.buildExportFileName()
        return MediaStoreSaver.savePublicDownloadTextFile(app, fileName, report)
    }

    fun writeLogReportToUri(uri: Uri): Boolean {
        return runCatching {
            val report = AppLogger.buildFullReport()
            app.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(report.toByteArray(Charsets.UTF_8))
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }
}
