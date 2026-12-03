package com.subcolab.android.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subcolab.android.SubcolabApp
import com.subcolab.android.colab.AuthUiState
import com.subcolab.android.media.AudioLibraryScanner
import com.subcolab.android.media.LocalAudioExtractor
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.AudioPlaylist
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.JobProgressState
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.SavedAudioFolder
import com.subcolab.android.model.SubtitleRetranslateOptions
import com.subcolab.android.model.ThemeMode
import com.subcolab.android.model.WhisperModels
import com.subcolab.android.model.WorkflowMode
import com.subcolab.android.service.SubcolabForegroundService
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.MediaStoreSaver
import com.subcolab.android.util.SubtitleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SubcolabApp
    private val coordinator = app.coordinator
    private val musicController = app.musicController
    private val authManager = app.authManager
    private val settingsRepo = app.settingsRepository

    val jobState: StateFlow<JobProgressState> = coordinator.state
    val playerState: StateFlow<JobProgressState> = coordinator.playerState
    val liveSrtRevision: StateFlow<Long> = coordinator.liveSrtRevision
    val playerSrtRevision: StateFlow<Long> = coordinator.playerSrtRevision
    val musicState: StateFlow<MusicPlaybackState> = musicController.state
    val authState: StateFlow<AuthUiState> = authManager.authState
    val settings: StateFlow<AppSettings> = settingsRepo.settings
    val lastCrashText: StateFlow<String?> = AppLogger.lastCrashText
    val debugLogs: StateFlow<List<String>> = AppLogger.logs

    private val audioRescanSignal = MutableStateFlow(0)

    val audioTracks: StateFlow<List<AudioTrackItem>> = combine(
        coordinator.state.map { it.savedPacks }.distinctUntilChanged(),
        settingsRepo.settings.map { it.customAudioFolders }.distinctUntilChanged(),
        audioRescanSignal,
    ) { packs, folders, _ ->
        packs to folders
    }.mapLatest { (packs, folders) ->
        AudioLibraryScanner.buildUnifiedAudioLibrary(app, packs, folders)
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val initialUrl = if (coordinator.state.value.mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES) {
        ""
    } else {
        coordinator.state.value.currentUrl
    }
    private val _urlInput = MutableStateFlow(initialUrl)
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _selectedLang = MutableStateFlow(coordinator.state.value.sourceLang.ifBlank { "auto" })
    val selectedLang: StateFlow<String> = _selectedLang.asStateFlow()

    private val _selectedLocalVideoUri = MutableStateFlow(
        if (coordinator.state.value.mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES) {
            coordinator.state.value.currentUrl.takeIf { it.isNotBlank() }
        } else null,
    )
    val selectedLocalVideoUri: StateFlow<String?> = _selectedLocalVideoUri.asStateFlow()

    private val _selectedLocalVideoName = MutableStateFlow(coordinator.state.value.selectedLocalVideoName)
    val selectedLocalVideoName: StateFlow<String?> = _selectedLocalVideoName.asStateFlow()

    fun setUrlInput(raw: String) {
        _urlInput.value = raw
    }

    fun setSelectedLang(langCodeOrName: String) {
        _selectedLang.value = langCodeOrName.ifBlank { "auto" }
    }

    fun startTranslationJob(workflowMode: WorkflowMode = WorkflowMode.WATCH_NOW) {
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = workflowMode,
            fromExternalShare = false,
            reusePreviousCache = false,
        )
    }

    fun startWatchNowJob() = startTranslationJob(WorkflowMode.WATCH_NOW)

    fun startDownloadJob(maxHeight: Int = 720) {
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = WorkflowMode.DOWNLOAD_AND_TRANSLATE,
            fromExternalShare = false,
            reusePreviousCache = false,
            videoMaxHeight = maxHeight,
        )
    }

    fun startDirectVideoJob(maxHeight: Int = 720) {
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = WorkflowMode.DIRECT_VIDEO_ONLY,
            fromExternalShare = false,
            reusePreviousCache = false,
            videoMaxHeight = maxHeight,
        )
    }

    fun startDirectAudioJob() {
        coordinator.startUrlJob(
            rawUrl = _urlInput.value,
            sourceLang = _selectedLang.value,
            workflowMode = WorkflowMode.DIRECT_AUDIO_ONLY,
            fromExternalShare = false,
            reusePreviousCache = false,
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

    fun startLocalVideoJob() {
        val uri = _selectedLocalVideoUri.value ?: return
        coordinator.startLocalVideoJob(
            videoUriString = uri,
            sourceLang = _selectedLang.value,
        )
    }

    fun redownloadPackVideo(packId: String, maxHeight: Int = 720) {
        coordinator.redownloadPackVideo(packId, maxHeight)
    }

    fun redownloadPackAudio(packId: String, formatId: String? = null) {
        coordinator.redownloadPackAudio(packId, formatId)
    }

    fun refreshPackFormats(packId: String) {
        coordinator.refreshPackFormats(packId)
    }

    fun renameSavedPack(packId: String, newName: String): Boolean {
        val ok = coordinator.renameSavedPack(packId, newName)
        if (ok) {
            val clean = MediaStoreSaver.sanitizeFileStem(newName).replace('_', ' ')
            musicController.updateTrackMetadataIfPresent(packId, clean)
        }
        return ok
    }

    fun retranslatePackSubtitles(packId: String, options: SubtitleRetranslateOptions) {
        coordinator.retranslatePackSubtitles(packId, options)
    }

    fun openSavedPackInPlayer(packId: String): Boolean {
        return coordinator.openSavedPackInPlayer(packId)
    }

    fun ensurePackThumbnail(packId: String) {
        coordinator.ensurePackThumbnail(packId)
    }

    fun deletePackPermanently(packId: String) {
        coordinator.deletePackPermanently(packId)
    }

    // ---- Audio Music Player & Queue & Playlists ----

    fun playAudioTrack(track: AudioTrackItem, queue: List<AudioTrackItem> = audioTracks.value) {
        val effectiveQueue = if (queue.any { it.id == track.id }) queue else listOf(track)
        musicController.playTrack(track, effectiveQueue)
    }

    fun playNextAudio(track: AudioTrackItem) {
        musicController.playNext(track)
    }

    fun addAudioToQueue(track: AudioTrackItem) {
        musicController.addToQueue(track)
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

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        coordinator.removeTrackFromPlaylist(playlistId, trackId)
    }

    fun downloadVideoForAudioTrack(packId: String?): String? {
        return coordinator.downloadVideoForAudioTrack(packId, maxHeight = 720)
    }

    suspend fun loadLyricsForTrack(track: AudioTrackItem): List<LyricsLine> = withContext(Dispatchers.IO) {
        val path = track.lyricsPath ?: return@withContext emptyList()
        SubtitleManager.loadLyricsFromFile(File(path))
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
        audioRescanSignal.value++
    }

    fun removeCustomAudioFolder(treeUriString: String) {
        settingsRepo.update { cur ->
            cur.copy(
                customAudioFolders = cur.customAudioFolders.filterNot { it.treeUriString == treeUriString },
            )
        }
        audioRescanSignal.value++
    }

    fun rescanAudioLibrary() {
        audioRescanSignal.value++
    }

    fun runPrevious() {
        coordinator.runPreviousJob()
    }

    fun resumePreviousJob() {
        coordinator.resumePreviousJob()
    }

    suspend fun retryPlayback(): Pair<String, String?>? {
        return coordinator.retryPlayerStream()
    }

    fun prepareNewLink() {
        _urlInput.value = ""
        _selectedLocalVideoUri.value = null
        _selectedLocalVideoName.value = null
    }

    fun cancelCurrentJob() {
        coordinator.cancelCurrentJob()
    }

    fun stopT4Gpu() {
        coordinator.stopT4Gpu()
    }

    fun dismissReadyPrompt() {
        coordinator.dismissReadyPrompt()
    }

    fun onPlayerOpened(context: Context) {
        coordinator.dismissReadyPrompt()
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

    fun signInWithLoopback(activityContext: Context) {
        viewModelScope.launch {
            val s = settingsRepo.settings.value
            val result = authManager.signInWithLoopback(
                activityContext = activityContext,
                customClientId = s.customOauthClientId,
                customClientSecret = s.customOauthClientSecret,
            )
            if (result.isSuccess) {
                app.prewarmT4IfSignedIn("oauth_loopback")
            }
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
            val result = authManager.completeCopyPasteFlow(code)
            if (result.isSuccess) {
                app.prewarmT4IfSignedIn("oauth_copypaste")
            }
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
        settingsRepo.update { it.copy(modelId = WhisperModels.normalize(modelId)) }
    }

    fun setThemeMode(mode: ThemeMode) {
        settingsRepo.update { it.copy(themeMode = mode) }
    }

    fun clearLastCrash() {
        AppLogger.clearLastCrash()
    }

    fun clearDebugLogs() {
        AppLogger.clearLogs()
    }

    fun buildFullLogReport(): String = AppLogger.buildFullReport()
}
