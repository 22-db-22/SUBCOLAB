package com.subcolab.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.colab.AuthUiState
import com.subcolab.android.media.ExtractedTrackQuery
import com.subcolab.android.media.LocalAudioExtractor
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.AudioPlaylist
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.AudioScanStatus
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.BatchItemStatus
import com.subcolab.android.model.BatchSubtitleItem
import com.subcolab.android.model.BatchSubtitleState
import com.subcolab.android.model.ColabModelRecipe
import com.subcolab.android.model.JobPhase
import com.subcolab.android.model.JobProgressState
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.MainTabLayout
import com.subcolab.android.model.PagerDestination
import com.subcolab.android.model.UnifiedPagerLayout
import com.subcolab.android.model.CanonicalMediaIdentity
import com.subcolab.android.model.ColdLaunchStateResolver
import com.subcolab.android.model.ColdLaunchUiState
import com.subcolab.android.model.DownloadDestinationRouter
import com.subcolab.android.model.ListScrollPosition
import com.subcolab.android.model.MediaClipDraftState
import com.subcolab.android.model.MediaDownloadDestination
import com.subcolab.android.model.MediaFolderTree
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.MoveItemKind
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.QueuePaginationHelpers
import com.subcolab.android.model.SavePackStatus
import com.subcolab.android.model.SavedPack
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.model.SubtitleRetranslateOptions
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.model.TranscriptFontFamily
import com.subcolab.android.model.VideoFormatOption
import com.subcolab.android.model.VideoFormatTier
import com.subcolab.android.model.VideoSearchHelper
import com.subcolab.android.model.WhisperLanguages
import com.subcolab.android.model.WhisperModels
import com.subcolab.android.model.WorkflowMode
import com.subcolab.android.service.FfmpegJobState
import com.subcolab.android.service.FfmpegJobStatus
import com.subcolab.android.ui.FormatProbeUiState
import com.subcolab.android.ui.components.ClipSectionSelector
import com.subcolab.android.ui.components.MoveToDialog
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.util.MediaDateFormatter
import com.subcolab.android.util.MediaStoreSaver
import com.subcolab.android.util.UrlUnwrapper
import com.subcolab.android.util.rememberCachedImageBitmap
import com.subcolab.android.vault.VaultHideOutcome
import com.subcolab.android.vault.VaultPinCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    urlInput: String,
    selectedLang: String,
    selectedLocalVideoUri: String?,
    selectedLocalVideoName: String?,
    clipDraft: MediaClipDraftState = MediaClipDraftState(),
    jobState: JobProgressState,
    authState: AuthUiState,
    settings: AppSettings,
    lastCrashText: String? = null,
    onUrlChange: (String) -> Unit,
    onSelectLang: (String) -> Unit,
    onClipDraftChange: ((MediaClipDraftState) -> MediaClipDraftState) -> Unit = {},
    onStartWatchNowJob: (cleanAudio: Boolean, vocalBoost: Boolean, highPrecisionBeam: Boolean) -> Unit,
    onStartDownloadJob: (cleanAudio: Boolean, vocalBoost: Boolean, highPrecisionBeam: Boolean) -> Unit,
    onStartDirectVideoJob: (maxHeight: Int) -> Unit = {},
    onStartDirectAudioJob: (AudioQualityPreference?) -> Unit = {},
    formatProbeState: FormatProbeUiState = FormatProbeUiState.Idle,
    onProbeFormats: () -> Unit = {},
    onSetProcessingEngine: (ProcessingEngine) -> Unit = {},
    onSetSubtitleQualityMode: (SubtitleQualityMode) -> Unit = {},
    onSetTranscribeModel: (String) -> Unit = {},
    onSetTranslateModel: (String) -> Unit = {},
    onPickLocalVideo: (Uri) -> Unit,
    onClearLocalVideo: () -> Unit,
    onStartLocalVideoJob: (cleanAudio: Boolean, vocalBoost: Boolean, highPrecisionBeam: Boolean) -> Unit,
    onPrepareNewLink: () -> Unit,
    onCancelJob: () -> Unit,
    onSkipCurrentJob: () -> Unit = {},
    onCancelAllJobs: () -> Unit = {},
    onClearCancelledPacks: () -> Unit = {},
    onResumeFailedPack: (packId: String) -> Unit = {},
    onStopT4Gpu: () -> Unit,
    onOpenPlayer: () -> Unit,
    onRedownloadPackVideo: (packId: String, maxHeight: Int) -> Unit = { _, _ -> },
    onRenameSavedPack: (packId: String, newName: String) -> Boolean = { _, _ -> false },
    onRetranslatePackSubtitles: (packId: String, options: SubtitleRetranslateOptions) -> Unit = { _, _ -> },
    onPlaySavedPack: (packId: String) -> Unit = {},
    onDeleteSavedPack: (packId: String, alsoDeleteFromDeviceStorage: Boolean) -> Unit = { _, _ -> },
    onDeleteAudioTrack: (track: AudioTrackItem, alsoDeleteFromDeviceStorage: Boolean) -> Unit = { _, _ -> },
    onEnsurePackThumbnail: (packId: String) -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenColabAuthSettings: () -> Unit = onOpenSettings,
    onOpenDebugLogs: () -> Unit = {},
    onDownloadLogsTxt: () -> Unit = {},
    onDismissLastCrash: () -> Unit = {},
    onDismissQuickTips: () -> Unit = {},
    onRemoveQueuedJob: (queueId: String) -> Unit = {},
    onSwitchToQueuedOffer: (queueId: String) -> Unit = {},
    onCancelQueuedOffer: (queueId: String) -> Unit = {},
    onTranslateTabVisible: () -> Unit = {},
    audioTracks: List<AudioTrackItem> = emptyList(),
    recentAudioTracks: List<AudioTrackItem> = emptyList(),
    podcastResumeStates: Map<String, PodcastResumeState> = emptyMap(),
    podcastPositionsMs: Map<String, Long> = emptyMap(),
    musicState: MusicPlaybackState = MusicPlaybackState(),
    liveMusicPositionMsFlow: StateFlow<Long>? = null,
    trackLyricsStates: Map<String, TrackLyricsState> = emptyMap(),
    audioScanStatus: AudioScanStatus = AudioScanStatus(),
    openAudioTabSignal: Int = 0,
    openPodcastsTabSignal: Int = 0,
    onPlayAudioTrack: (AudioTrackItem, List<AudioTrackItem>) -> Unit = { _, _ -> },
    onPlayAllAudioTracks: (List<AudioTrackItem>) -> Unit = {},
    onPlayNextAudio: (AudioTrackItem) -> Unit = {},
    onAddAudioToQueue: (AudioTrackItem) -> Unit = {},
    onJumpToQueueIndex: (Int) -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveQueueItem: (Int) -> Unit = {},
    onToggleMusicPlayPause: () -> Unit = {},
    onSeekMusic: (Long) -> Unit = {},
    onSeekMusicBy: (Long) -> Unit = { delta ->
        onSeekMusic(
            com.subcolab.android.player.MusicPlaybackController.computeSeekTargetMs(
                musicState.positionMs,
                musicState.durationMs,
                delta,
            ),
        )
    },
    onNextMusic: () -> Unit = {},
    onPrevMusic: () -> Unit = {},
    onToggleMusicShuffle: () -> Unit = {},
    onCycleMusicRepeat: () -> Unit = {},
    onSetMusicSpeed: (Float) -> Unit = {},
    onSetPodcastPlaybackSpeed: (Float) -> Unit = {},
    onStopMusic: () -> Unit = {},
    onCreatePlaylist: (String, List<String>) -> AudioPlaylist? = { _, _ -> null },
    onRenamePlaylist: (String, String) -> Boolean = { _, _ -> false },
    onDeletePlaylist: (String) -> Unit = {},
    onAddTrackToPlaylist: (String, String) -> Unit = { _, _ -> },
    onAddTracksToPlaylist: (String, List<String>) -> Unit = { _, _ -> },
    onRemoveTrackFromPlaylist: (String, String) -> Unit = { _, _ -> },
    onDownloadVideoForAudioTrack: (String?) -> String? = { null },
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery = {
        ExtractedTrackQuery(it.title, it.artist.orEmpty())
    },
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit = { _, _ -> },
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit = { _, _, _ -> },
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit = { _, _ -> },
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit = {},
    onGeneratePodcastTurboTranscript: (AudioTrackItem) -> Unit = onGenerateWhisperLyrics,
    onStopWhisperLyrics: (String) -> Unit = {},
    onDeleteTrackLyrics: (AudioTrackItem) -> Unit = {},
    onAddTranslationAndTranslitToLyrics: (AudioTrackItem) -> Unit = {},
    onRescanAudioLibrary: () -> Unit = {},
    onAudioTabSelectedChange: (Boolean) -> Unit = {},
    libraryPrefs: LibraryPrefsState = LibraryPrefsState(),
    onDismissBannerEvent: (String?) -> Unit = {},
    onImportLocalOrSharedAudioUri: suspend (Uri) -> AudioTrackItem? = { null },
    onMoveTrackToPodcasts: (AudioTrackItem) -> Unit = {},
    onRemoveTrackFromPodcasts: (AudioTrackItem) -> Unit = {},
    onRemoveTrackFromRecent: (AudioTrackItem) -> Unit = {},
    onMarkPodcastAsPlayed: (AudioTrackItem) -> Unit = {},
    onResetPodcastProgress: (AudioTrackItem) -> Unit = {},
    onHideAudioTrack: (AudioTrackItem) -> Unit = {},
    onEditAudioTrackMetadata: (track: AudioTrackItem, title: String, artist: String?, album: String?, year: String?, renameFile: Boolean) -> Boolean = { _, _, _, _, _, _ -> false },
    customModels: List<ColabModelRecipe> = emptyList(),
    isVaultUnlocked: Boolean = false,
    highlightedVideoPackId: String? = null,
    openVideosTabSignal: Int = 0,
    hasCustomVaultPin: () -> Boolean = { false },
    onUnlockVaultWithPin: (String) -> Boolean = { false },
    onSetupVaultPinAndUnlock: (String) -> Boolean = { false },
    onLockVault: () -> Unit = {},
    onImportLocalVideoToLibrary: (Uri, (SavedPack?) -> Unit) -> Unit = { _, cb -> cb(null) },
    onExtractAudioFromVideoPack: (String, (Result<SavedPack>) -> Unit) -> Unit = { _, cb ->
        cb(Result.failure(UnsupportedOperationException()))
    },
    onHideVideoPackToVault: (String, (Result<VaultHideOutcome>) -> Unit) -> Unit = { _, cb ->
        cb(Result.failure(UnsupportedOperationException()))
    },
    onUnhideVideoPackFromVault: (String, (Result<SavedPack>) -> Unit) -> Unit = { _, cb ->
        cb(Result.failure(UnsupportedOperationException()))
    },
    batchSubtitleState: BatchSubtitleState = BatchSubtitleState(),
    preselectVideoPackIds: List<String> = emptyList(),
    onConsumePreselectVideoPackIds: () -> Unit = {},
    promptInAppPickerName: String? = null,
    onConsumePromptInAppPicker: () -> Unit = {},
    onRequestVideoPermission: () -> Unit = {},
    onImportMultipleLocalVideosToLibrary: (List<Uri>, (List<SavedPack>) -> Unit) -> Unit = { _, cb -> cb(emptyList()) },
    onStartBatchSubtitles: (packIds: List<String>, options: SubtitleRetranslateOptions) -> Boolean = { _, _ -> false },
    onRetryFailedBatchSubtitles: () -> Boolean = { false },
    onSkipCurrentBatchSubtitleItem: () -> Unit = {},
    onCancelBatchSubtitles: () -> Unit = {},
    onDismissBatchSubtitleBanner: () -> Unit = {},
    keepScreenAwake: Boolean = false,
    onToggleKeepScreenAwake: () -> Unit = {},
    videoPodcastTracks: List<AudioTrackItem> = emptyList(),
    podcastFolders: List<PodcastFolder> = emptyList(),
    videoFolders: List<PodcastFolder> = emptyList(),
    isLocalDownloadActive: Boolean = false,
    isColabJobActive: Boolean = false,
    onCreatePodcastFolder: (name: String, initialItemKeys: List<String>, parentFolderId: String?) -> PodcastFolder? = { _, _, _ -> null },
    onRenamePodcastFolder: (folderId: String, newName: String) -> Boolean = { _, _ -> false },
    onMovePodcastFolder: (folderId: String, targetParentId: String?) -> Boolean = { _, _ -> false },
    onDeletePodcastFolder: (folderId: String) -> Unit = {},
    onAddItemsToPodcastFolder: (folderId: String, itemKeys: List<String>) -> Unit = { _, _ -> },
    onRemoveItemFromPodcastFolder: (folderId: String, itemKey: String) -> Unit = { _, _ -> },
    onSetItemPodcastFolders: (itemKey: String, folderIds: Set<String>) -> Unit = { _, _ -> },
    onCreateVideoFolder: (name: String, initialPackIds: List<String>, parentFolderId: String?) -> PodcastFolder? = { _, _, _ -> null },
    onRenameVideoFolder: (folderId: String, newName: String) -> Boolean = { _, _ -> false },
    onMoveVideoFolder: (folderId: String, targetParentId: String?) -> Boolean = { _, _ -> false },
    onDeleteVideoFolder: (folderId: String) -> Unit = {},
    onAddItemsToVideoFolder: (folderId: String, packIds: List<String>) -> Unit = { _, _ -> },
    onRemoveItemFromVideoFolder: (folderId: String, packId: String) -> Unit = { _, _ -> },
    onSetItemVideoFolders: (packId: String, folderIds: Set<String>) -> Unit = { _, _ -> },
    onPlayVideoPodcast: (String) -> Unit = {},
    onToggleVideoPackPodcast: (SavedPack, Boolean) -> Unit = { _, _ -> },
    onOpenVideoInFfmpegEditor: (SavedPack) -> Unit = {},
    onOpenMultipleVideosInFfmpegEditor: (List<SavedPack>) -> Unit = {},
    onOpenAudioInFfmpegEditor: (AudioTrackItem) -> Unit = {},
    onOpenMultipleAudiosInFfmpegEditor: (List<AudioTrackItem>) -> Unit = {},
    onEnqueueBatchUrl: (url: String, mode: WorkflowMode, videoMaxHeight: Int, audioQuality: AudioQualityPreference) -> Unit = { _, _, _, _ -> },
    ffmpegJobState: FfmpegJobState = FfmpegJobState(),
    openFfmpegTabSignal: Int = 0,
    onCancelFfmpegJob: () -> Unit = {},
    onDismissFfmpegError: () -> Unit = {},
    onOpenFfmpegEditorFromTab: () -> Unit = {},
    onSetTranscriptFontFamily: (TranscriptFontFamily) -> Unit = {},
    onSetTranscriptTextSizeSp: (Int) -> Unit = {},
    onExportTranscriptTxt: (fileName: String, content: String) -> Unit = { _, _ -> },
    onStartDirectVideoJobTo: (maxHeight: Int, dest: MediaDownloadDestination, folderId: String?) -> Unit = { h, _, _ ->
        onStartDirectVideoJob(h)
    },
    onStartDirectAudioJobTo: (AudioQualityPreference?, MediaDownloadDestination, String?) -> Unit = { q, _, _ ->
        onStartDirectAudioJob(q)
    },
    onMoveTrackToDestination: (AudioTrackItem, MoveDestinationTab, String?) -> Unit = { _, _, _ -> },
    onMoveVideoPackToDestination: (String, MoveDestinationTab, String?) -> Unit = { _, _, _ -> },
    onSetAudioDownloadDestination: (MediaDownloadDestination, String?) -> Unit = { _, _ -> },
    onSetVideoDownloadDestination: (MediaDownloadDestination, String?) -> Unit = { _, _ -> },
    onUpdateColdLaunchState: ((ColdLaunchUiState) -> ColdLaunchUiState) -> Unit = {},
    onRestoreLastPlayingMediaIfIdle: () -> Unit = {},
    onRegisterScrollSnapshotProvider: ((() -> Map<String, ListScrollPosition>)?) -> Unit = {},
    onImportLocalVideosIntoFolder: (uris: List<Uri>, targetFolderId: String?) -> Unit = { _, _ -> },
    onImportPodcastUrisIntoFolder: (uris: List<Uri>, targetFolderId: String?) -> Unit = { _, _ -> },
    onImportMultipleAudioUris: (uris: List<Uri>) -> Unit = {},
    onImportAudiobooks: (uris: List<Uri>, asSingleMultiFileBook: Boolean, onDone: (Int, Int, Int) -> Unit) -> Unit = { _, _, cb -> cb(0, 0, 0) },
    onPlayAudiobook: (com.subcolab.android.model.AudiobookEntry, Int, Long?) -> Unit = { _, _, _ -> },
    onSetAudiobookSpeed: (String, Float) -> Unit = { _, _ -> },
    onSetAudiobookSleepTimer: (com.subcolab.android.model.SleepTimerPreset) -> Unit = {},
    onSetAudiobookVolumeBoost: (Boolean) -> Unit = {},
    onUndoAudiobookJump: (String) -> Boolean = { false },
    onUpdateAudiobookSettings: ((com.subcolab.android.model.AudiobookSettingsState) -> com.subcolab.android.model.AudiobookSettingsState) -> Unit = {},
    onReorderAudiobookChapters: (String, Int, Int) -> Unit = { _, _, _ -> },
    onRemoveAudiobookChapter: (String, Int) -> Unit = { _, _ -> },
    onMarkAudiobookCompleted: (String) -> Unit = {},
    onResetAudiobookProgress: (String) -> Unit = {},
    onMoveAudiobookToDestination: (com.subcolab.android.model.AudiobookEntry, MoveDestinationTab, String?) -> Unit = { _, _, _ -> },
    onDeleteAudiobook: (String) -> Unit = {},
    onBackfillAudiobookMetadata: (String) -> Unit = {},
    audiobookSyncJobState: com.subcolab.android.model.AudiobookSyncJobState = com.subcolab.android.model.AudiobookSyncJobState(),
    onAttachAudiobookEbook: (bookId: String, uriString: String, format: com.subcolab.android.model.EbookFormat, displayName: String) -> Unit = { _, _, _, _ -> },
    onRemoveAudiobookEbook: (bookId: String) -> Unit = {},
    onUpdateAudiobookEntry: (bookId: String, (com.subcolab.android.model.AudiobookEntry) -> com.subcolab.android.model.AudiobookEntry) -> Unit = { _, _ -> },
    onStartAudiobookSync: (bookId: String, rangeStartMs: Long, rangeDurationMs: Long, mode: com.subcolab.android.model.AudiobookSyncJobMode) -> Unit = { _, _, _, _ -> },
    onCancelAudiobookSync: () -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val coroutineScope = rememberCoroutineScope()
    val audioAddMusicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            onImportMultipleAudioUris(uris)
        }
    }

    val cancelledOrErrorPacks = remember(jobState.savedPacks) {
        jobState.savedPacks.filter { it.isCancelled || it.isError }
    }
    val videoPacks = remember(jobState.savedPacks, isVaultUnlocked, highlightedVideoPackId, libraryPrefs.podcastKeys) {
        val visible = CanonicalMediaIdentity.deduplicatePacks(
            jobState.savedPacks.filter {
                !it.isCancelled && !it.isError && (it.hasVideo || it.hasSubtitles) &&
                    (!it.isHiddenInVault || isVaultUnlocked) &&
                    AppPrivateStateStore.videoPodcastKeyForPack(it.effectiveId) !in libraryPrefs.podcastKeys
            },
        )
        val hl = highlightedVideoPackId
        if (hl.isNullOrBlank()) visible
        else visible.sortedByDescending { it.effectiveId == hl }
    }

    val musicTrackCount = remember(audioTracks) { audioTracks.count { !it.isPodcast } }
    val podcastTrackCount = remember(audioTracks, videoPodcastTracks) {
        audioTracks.count { it.isPodcast } + videoPodcastTracks.size
    }

    val hasCancelledTab = cancelledOrErrorPacks.isNotEmpty()
    val showFfmpegTab = ffmpegJobState.isVisibleInTab
    val visibleTabs = remember(hasCancelledTab, showFfmpegTab) {
        MainTabLayout.computeVisibleTabs(
            hasCancelledOrError = hasCancelledTab,
            showFfmpegTab = showFfmpegTab,
        )
    }
    val pages = remember(hasCancelledTab, showFfmpegTab) {
        UnifiedPagerLayout.computePages(
            hasCancelledOrError = hasCancelledTab,
            showFfmpegTab = showFfmpegTab,
        )
    }

    val initialColdDest = remember {
        val restored = ColdLaunchStateResolver.restoreDestination(libraryPrefs.coldLaunchState)
        UnifiedPagerLayout.resolveSafeDestination(restored, pages)
    }
    var selectedDestination by remember { mutableStateOf<PagerDestination>(initialColdDest) }
    val selectedTab = selectedDestination.topTab
    var lastSettledPages by remember { mutableStateOf(pages) }
    val pagerState = rememberPagerState(
        initialPage = UnifiedPagerLayout.pageIndexOf(initialColdDest, pages),
        pageCount = { pages.size },
    )
    val initialVideosScroll = remember { libraryPrefs.coldLaunchState.scrollPositions["videos"] }
    val videosListState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialVideosScroll?.firstVisibleItemIndex?.coerceAtLeast(0) ?: 0,
        initialFirstVisibleItemScrollOffset = initialVideosScroll?.firstVisibleItemScrollOffset?.coerceAtLeast(0) ?: 0,
    )
    val audioTabUiState = rememberAudioTabUiState()
    LaunchedEffect(Unit) {
        val savedScrolls = libraryPrefs.coldLaunchState.scrollPositions
        AudioBrowseMode.entries.forEach { mode ->
            savedScrolls["audio:${mode.name}"]?.let { pos ->
                if (pos.firstVisibleItemIndex > 0 || pos.firstVisibleItemScrollOffset > 0) {
                    runCatching {
                        audioTabUiState.listStateFor(mode).scrollToItem(
                            pos.firstVisibleItemIndex.coerceAtLeast(0),
                            pos.firstVisibleItemScrollOffset.coerceAtLeast(0),
                        )
                    }
                }
            }
        }
    }
    var lastSavedTopTabName by remember { mutableStateOf(initialColdDest.topTab.name) }
    LaunchedEffect(selectedDestination) {
        val topTab = selectedDestination.topTab
        val safeTop = ColdLaunchStateResolver.sanitizeTabForPersistence(topTab)
        val audioSubName = (selectedDestination as? PagerDestination.Audio)?.mode?.name
        if (topTab == safeTop && (safeTop.name != lastSavedTopTabName || audioSubName != null)) {
            lastSavedTopTabName = safeTop.name
            onUpdateColdLaunchState { cur ->
                cur.copy(
                    lastTabName = safeTop.name,
                    lastAudioSubTabName = audioSubName ?: cur.lastAudioSubTabName,
                )
            }
        }
    }
    var coldMediaRestoreAttempted by remember { mutableStateOf(false) }
    LaunchedEffect(audioTracks.size, videoPodcastTracks.size) {
        if (!coldMediaRestoreAttempted && (audioTracks.isNotEmpty() || videoPodcastTracks.isNotEmpty())) {
            coldMediaRestoreAttempted = true
            onRestoreLastPlayingMediaIfIdle()
        }
    }
    val collectScrollPositions: () -> Map<String, ListScrollPosition> = remember(videosListState, audioTabUiState) {
        {
            buildMap {
                put(
                    "videos",
                    ListScrollPosition(
                        firstVisibleItemIndex = videosListState.firstVisibleItemIndex,
                        firstVisibleItemScrollOffset = videosListState.firstVisibleItemScrollOffset,
                    ),
                )
                AudioBrowseMode.entries.forEach { mode ->
                    val st = audioTabUiState.listStateFor(mode)
                    put(
                        "audio:${mode.name}",
                        ListScrollPosition(
                            firstVisibleItemIndex = st.firstVisibleItemIndex,
                            firstVisibleItemScrollOffset = st.firstVisibleItemScrollOffset,
                        ),
                    )
                }
            }
        }
    }
    DisposableEffect(collectScrollPositions) {
        onRegisterScrollSnapshotProvider(collectScrollPositions)
        onDispose {
            val snaps = collectScrollPositions()
            onUpdateColdLaunchState { cur ->
                cur.copy(scrollPositions = cur.scrollPositions + snaps)
            }
            onRegisterScrollSnapshotProvider(null)
        }
    }
    var audioHeaderHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val audioHeaderTopPadding = if (audioHeaderHeightPx > 0) {
        with(density) { audioHeaderHeightPx.toDp() }
    } else {
        118.dp
    }

    // Keep selection pinned to the exact PagerDestination key whenever dynamic left-side tabs appear/hide.
    LaunchedEffect(pages) {
        val safeDest = UnifiedPagerLayout.resolveSafeDestination(selectedDestination, pages)
        if (safeDest != selectedDestination) {
            selectedDestination = safeDest
        }
        val targetIndex = UnifiedPagerLayout.pageIndexOf(safeDest, pages)
        if (pagerState.currentPage != targetIndex) {
            pagerState.scrollToPage(targetIndex)
        }
        lastSettledPages = pages
    }

    LaunchedEffect(pagerState.currentPage, pages) {
        // Ignore the transient frame where dynamic left tabs changed before scrollToPage finishes.
        if (pages !== lastSettledPages) return@LaunchedEffect
        val currentDest = pages.getOrNull(pagerState.currentPage)
        if (currentDest != null && currentDest != selectedDestination) {
            selectedDestination = currentDest
        }
    }

    val navigateToDestination: (PagerDestination) -> Unit = { dest ->
        if (dest in pages) {
            selectedDestination = dest
            val idx = UnifiedPagerLayout.pageIndexOf(dest, pages)
            coroutineScope.launch { pagerState.animateScrollToPage(idx) }
        }
    }

    val navigateToTab: (MainTab) -> Unit = { tab ->
        navigateToDestination(UnifiedPagerLayout.defaultDestinationFor(tab))
    }

    var prewarmRequestedForTranslate by remember { mutableStateOf(false) }
    LaunchedEffect(selectedTab) {
        onAudioTabSelectedChange(
            selectedTab == MainTab.AUDIO || selectedTab == MainTab.PODCASTS || selectedTab == MainTab.AUDIOBOOKS,
        )
        if (selectedTab == MainTab.GENERAL && !prewarmRequestedForTranslate) {
            prewarmRequestedForTranslate = true
            onTranslateTabVisible()
        }
    }
    LaunchedEffect(openAudioTabSignal) {
        if (openAudioTabSignal > 0 && selectedTab != MainTab.AUDIO) {
            navigateToTab(MainTab.AUDIO)
        }
    }
    LaunchedEffect(openPodcastsTabSignal) {
        if (openPodcastsTabSignal > 0 && selectedTab != MainTab.PODCASTS) {
            navigateToTab(MainTab.PODCASTS)
        }
    }
    LaunchedEffect(openVideosTabSignal) {
        if (openVideosTabSignal > 0 && selectedTab != MainTab.VIDEOS) {
            navigateToTab(MainTab.VIDEOS)
        }
    }
    LaunchedEffect(openFfmpegTabSignal, showFfmpegTab) {
        if (openFfmpegTabSignal > 0 && showFfmpegTab && selectedTab != MainTab.FFMPEG) {
            navigateToTab(MainTab.FFMPEG)
        }
    }

    var showLanguagePickerDialog by remember { mutableStateOf(false) }
    var showBatchListSheet by remember { mutableStateOf(false) }
    var languagePickerTargetForPack by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var nowPlayingInitialTab by remember { mutableIntStateOf(0) }
    val sheetReveal = remember { Animatable(0f) }

    LaunchedEffect(musicState.isActiveSession) {
        if (!musicState.isActiveSession && sheetReveal.value > 0f) {
            sheetReveal.snapTo(0f)
        }
    }
    BackHandler(enabled = musicState.isActiveSession && sheetReveal.value > 0.05f) {
        coroutineScope.launch {
            sheetReveal.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 380f))
        }
    }

    var videoResolutionDialogPack by remember { mutableStateOf<SavedPack?>(null) }
    var renameDialogPack by remember { mutableStateOf<SavedPack?>(null) }
    var subtitleOptionsDialogPack by remember { mutableStateOf<SavedPack?>(null) }
    var batchOptionsDialogPackIds by remember { mutableStateOf<List<String>?>(null) }
    var isBatchSelectMode by remember { mutableStateOf(false) }
    var selectedBatchPackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingHideVaultPinPack by remember { mutableStateOf<SavedPack?>(null) }
    var deleteDialogPack by remember { mutableStateOf<SavedPack?>(null) }
    var activeInAppPickerPromptName by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(promptInAppPickerName) {
        val name = promptInAppPickerName?.takeIf { it.isNotBlank() }
        if (name != null) {
            activeInAppPickerPromptName = name
            onConsumePromptInAppPicker()
            if (selectedTab != MainTab.VIDEOS) {
                navigateToTab(MainTab.VIDEOS)
            }
        }
    }

    LaunchedEffect(videoPacks) {
        val visibleIds = videoPacks.mapTo(HashSet(videoPacks.size)) { it.effectiveId }
        val filtered = selectedBatchPackIds.filter { it in visibleIds }.toSet()
        if (filtered != selectedBatchPackIds) {
            selectedBatchPackIds = filtered
            if (filtered.isEmpty() && isBatchSelectMode) {
                isBatchSelectMode = false
            }
        }
    }

    LaunchedEffect(preselectVideoPackIds) {
        if (preselectVideoPackIds.isNotEmpty()) {
            selectedBatchPackIds = preselectVideoPackIds.toSet()
            isBatchSelectMode = true
            onConsumePreselectVideoPackIds()
            if (selectedTab != MainTab.VIDEOS) {
                navigateToTab(MainTab.VIDEOS)
            }
        }
    }

    BackHandler(enabled = isBatchSelectMode && selectedTab == MainTab.VIDEOS) {
        isBatchSelectMode = false
        selectedBatchPackIds = emptySet()
    }

    val localVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        if (uris.size == 1) {
            val uri = uris.first()
            coroutineScope.launch {
                val probe = withContext(Dispatchers.IO) {
                    LocalAudioExtractor.inspectLocalMediaUri(context, uri)
                }
                if (!probe.hasVideo && probe.hasAudio) {
                    val imported = onImportLocalOrSharedAudioUri(uri)
                    if (imported != null) {
                        onPlayAudioTrack(imported, listOf(imported))
                        Toast.makeText(context, "Added to Audio: ${imported.title}", Toast.LENGTH_SHORT).show()
                        navigateToTab(MainTab.AUDIO)
                    } else {
                        Toast.makeText(context, "Could not open selected audio file", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    onImportLocalVideoToLibrary(uri) { imported ->
                        if (imported != null) {
                            Toast.makeText(context, "Opened in Videos: ${imported.displayName}", Toast.LENGTH_SHORT).show()
                            navigateToTab(MainTab.VIDEOS)
                        } else {
                            onRequestVideoPermission()
                            Toast.makeText(context, "Could not open selected video in place", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        } else {
            coroutineScope.launch {
                val (audioUris, videoUris) = withContext(Dispatchers.IO) {
                    val audios = mutableListOf<Uri>()
                    val videos = mutableListOf<Uri>()
                    for (uri in uris) {
                        val probe = LocalAudioExtractor.inspectLocalMediaUri(context, uri)
                        if (!probe.hasVideo && probe.hasAudio) {
                            audios += uri
                        } else {
                            videos += uri
                        }
                    }
                    audios to videos
                }

                var importedAudioCount = 0
                for (audioUri in audioUris) {
                    if (onImportLocalOrSharedAudioUri(audioUri) != null) {
                        importedAudioCount++
                    }
                }

                if (videoUris.isNotEmpty()) {
                    onImportMultipleLocalVideosToLibrary(videoUris) { importedPacks ->
                        if (importedPacks.size >= 2) {
                            selectedBatchPackIds = importedPacks.map { it.effectiveId }.toSet()
                            isBatchSelectMode = true
                            val audioNote = if (importedAudioCount > 0) " (+$importedAudioCount audio)" else ""
                            Toast.makeText(
                                context,
                                "Imported ${importedPacks.size} videos$audioNote — tap Get Subtitles to run batch.",
                                Toast.LENGTH_SHORT,
                            ).show()
                            navigateToTab(MainTab.VIDEOS)
                        } else if (importedPacks.size == 1) {
                            Toast.makeText(
                                context,
                                "Opened in Videos: ${importedPacks.first().displayName}",
                                Toast.LENGTH_SHORT,
                            ).show()
                            navigateToTab(MainTab.VIDEOS)
                        } else if (importedAudioCount > 0) {
                            Toast.makeText(
                                context,
                                "Added $importedAudioCount audio track(s) to Audio tab.",
                                Toast.LENGTH_SHORT,
                            ).show()
                            navigateToTab(MainTab.AUDIO)
                        } else {
                            Toast.makeText(context, "Could not import selected media files", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else if (importedAudioCount > 0) {
                    Toast.makeText(context, "Added $importedAudioCount audio track(s) to Audio tab.", Toast.LENGTH_SHORT).show()
                    navigateToTab(MainTab.AUDIO)
                } else {
                    Toast.makeText(context, "Could not open selected files", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val isSingleJobRunning = jobState.phase in setOf(
        JobPhase.BOOTING_GPU,
        JobPhase.EXTRACTING_STREAM,
        JobPhase.LOADING_MODEL,
        JobPhase.TRANSLATING,
        JobPhase.SAVING_PACK,
    )
    val isRunning = isSingleJobRunning || batchSubtitleState.isRunning
    val effectiveColabBusy = isColabJobActive || batchSubtitleState.isRunning || jobState.phase in setOf(
        JobPhase.BOOTING_GPU,
        JobPhase.LOADING_MODEL,
        JobPhase.TRANSLATING,
    )
    val effectiveLocalDownloadPackId = jobState.activePackId?.takeIf {
        isLocalDownloadActive || jobState.phase in setOf(JobPhase.EXTRACTING_STREAM, JobPhase.SAVING_PACK)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val sheetMaxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = SubcolabColors.Obsidian,
        topBar = {
            Column(modifier = Modifier.background(SubcolabColors.Obsidian)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = SubcolabColors.Obsidian,
                        titleContentColor = SubcolabColors.TextPrimary,
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SubcolabColors.SubtitleYellow),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ClosedCaption,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "SUBCOLAB",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 19.sp,
                                        maxLines = 1,
                                    )
                                    Surface(
                                        onClick = onToggleKeepScreenAwake,
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (keepScreenAwake) {
                                            SubcolabColors.SubtitleYellow.copy(alpha = 0.22f)
                                        } else {
                                            SubcolabColors.SurfaceElevated
                                        },
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = if (keepScreenAwake) {
                                                SubcolabColors.SubtitleYellow
                                            } else {
                                                SubcolabColors.BorderSubtle
                                            },
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Lightbulb,
                                                contentDescription = if (keepScreenAwake) {
                                                    "WakeLock ON — Keep screen awake"
                                                } else {
                                                    "WakeLock OFF — Allow screen sleep"
                                                },
                                                tint = if (keepScreenAwake) {
                                                    SubcolabColors.SubtitleYellow
                                                } else {
                                                    SubcolabColors.TextSecondary
                                                },
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = if (keepScreenAwake) "Awake" else "Wake",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (keepScreenAwake) {
                                                    SubcolabColors.SubtitleYellow
                                                } else {
                                                    SubcolabColors.TextSecondary
                                                },
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "Live AI Video Translator",
                                    fontSize = 11.sp,
                                    color = SubcolabColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showAboutDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "About SUBCOLAB",
                                tint = SubcolabColors.TextSecondary,
                            )
                        }
                        IconButton(onClick = onOpenDebugLogs) {
                            Icon(
                                imageVector = Icons.Default.BugReport,
                                contentDescription = "Crash & Debug Logs",
                                tint = if (!lastCrashText.isNullOrBlank()) SubcolabColors.DangerRed else SubcolabColors.SkyTextStrong,
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Settings",
                                tint = SubcolabColors.TextPrimary,
                            )
                        }
                    },
                )

                // v3.1.2: Slim unclipped T4 status strip directly below TopAppBar (never clipped by 64dp title slot).
                if (jobState.isGpuWarm) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = SubcolabColors.GpuCyan.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.55f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 32.dp)
                                    .padding(start = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(SubcolabColors.GpuCyan),
                                )
                                Text(
                                    text = "T4 Warm",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SubcolabColors.SkyTextStrong,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = "•",
                                    fontSize = 11.sp,
                                    color = SubcolabColors.TextSecondary,
                                    maxLines = 1,
                                )
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 32.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .clickable(onClick = onStopT4Gpu)
                                        .padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Close T4",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SubcolabColors.DangerRed,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                val activeDestination = if (pages === lastSettledPages) {
                    pages.getOrNull(pagerState.currentPage) ?: selectedDestination
                } else {
                    selectedDestination
                }
                val activeTabEnum = activeDestination.topTab
                val targetIndicatorColor = when (activeTabEnum) {
                    MainTab.CANCELLED_ERROR -> SubcolabColors.DangerRed
                    MainTab.FFMPEG -> if (ffmpegJobState.status == FfmpegJobStatus.FAILED) {
                        SubcolabColors.DangerRed
                    } else {
                        SubcolabColors.AccentFfmpeg
                    }
                    MainTab.VIDEOS -> SubcolabColors.AccentVideos
                    MainTab.AUDIOBOOKS -> SubcolabColors.AccentAudiobooks
                    MainTab.PODCASTS -> SubcolabColors.AccentPodcasts
                    MainTab.AUDIO -> SubcolabColors.AccentAudio
                    MainTab.GENERAL -> SubcolabColors.AccentGeneral
                }
                val tabIndicatorColor by animateColorAsState(
                    targetValue = targetIndicatorColor,
                    animationSpec = tween(200),
                    label = "home_tab_indicator_color",
                )
                val useScrollableTabs = visibleTabs.size > 4
                val tabsContent: @Composable () -> Unit = {
                    visibleTabs.forEach { tab ->
                        when (tab) {
                            MainTab.CANCELLED_ERROR -> HomeTopTabItem(
                                selected = activeTabEnum == MainTab.CANCELLED_ERROR,
                                label = "Errors (${cancelledOrErrorPacks.size})",
                                icon = Icons.Rounded.ErrorOutline,
                                accentColor = SubcolabColors.DangerRed,
                                compactVertical = false,
                                onClick = { navigateToTab(MainTab.CANCELLED_ERROR) },
                            )
                            MainTab.FFMPEG -> HomeTopTabItem(
                                selected = activeTabEnum == MainTab.FFMPEG,
                                label = if (ffmpegJobState.status == FfmpegJobStatus.FAILED) "FFmpeg !" else "FFmpeg",
                                icon = Icons.Rounded.ContentCut,
                                accentColor = if (ffmpegJobState.status == FfmpegJobStatus.FAILED) {
                                    SubcolabColors.DangerRed
                                } else {
                                    SubcolabColors.AccentFfmpeg
                                },
                                compactVertical = false,
                                showSpinner = ffmpegJobState.isRunning,
                                onClick = { navigateToTab(MainTab.FFMPEG) },
                            )
                            MainTab.GENERAL -> HomeTopTabItem(
                                selected = activeTabEnum == MainTab.GENERAL,
                                label = "General",
                                icon = Icons.Rounded.AutoAwesome,
                                accentColor = SubcolabColors.AccentGeneral,
                                compactVertical = !useScrollableTabs,
                                onClick = { navigateToTab(MainTab.GENERAL) },
                            )
                            MainTab.VIDEOS -> HomeTopTabItem(
                                selected = activeTabEnum == MainTab.VIDEOS,
                                label = if (videoPacks.isNotEmpty()) "Videos (${videoPacks.size})" else "Videos",
                                icon = Icons.Rounded.VideoLibrary,
                                accentColor = SubcolabColors.AccentVideos,
                                compactVertical = !useScrollableTabs,
                                onClick = { navigateToTab(MainTab.VIDEOS) },
                            )
                            MainTab.AUDIOBOOKS -> HomeTopTabItem(
                                selected = activeTabEnum == MainTab.AUDIOBOOKS,
                                label = if (libraryPrefs.audiobooks.isNotEmpty()) {
                                    "Audiobooks (${libraryPrefs.audiobooks.size})"
                                } else {
                                    "Audiobooks"
                                },
                                icon = Icons.AutoMirrored.Rounded.MenuBook,
                                accentColor = SubcolabColors.AccentAudiobooks,
                                compactVertical = !useScrollableTabs,
                                onClick = { navigateToTab(MainTab.AUDIOBOOKS) },
                            )
                            MainTab.PODCASTS -> HomeTopTabItem(
                                selected = activeTabEnum == MainTab.PODCASTS,
                                label = if (podcastTrackCount > 0) "Podcasts ($podcastTrackCount)" else "Podcasts",
                                icon = Icons.Rounded.Podcasts,
                                accentColor = SubcolabColors.AccentPodcasts,
                                compactVertical = !useScrollableTabs,
                                onClick = { navigateToTab(MainTab.PODCASTS) },
                            )
                            MainTab.AUDIO -> HomeTopTabItem(
                                selected = activeTabEnum == MainTab.AUDIO,
                                label = if (musicTrackCount > 0) "Music ($musicTrackCount)" else "Music",
                                icon = Icons.Rounded.MusicNote,
                                accentColor = SubcolabColors.AccentAudio,
                                compactVertical = !useScrollableTabs,
                                onClick = { navigateToTab(MainTab.AUDIO) },
                            )
                        }
                    }
                }

                val safeSelectedIdx = UnifiedPagerLayout.topTabIndexOf(activeDestination, visibleTabs)
                    .coerceIn(0, (visibleTabs.size - 1).coerceAtLeast(0))
                if (useScrollableTabs) {
                    ScrollableTabRow(
                        selectedTabIndex = safeSelectedIdx,
                        edgePadding = 8.dp,
                        containerColor = SubcolabColors.Obsidian,
                        contentColor = tabIndicatorColor,
                        indicator = { tabPositions ->
                            val idx = safeSelectedIdx.coerceIn(0, (tabPositions.size - 1).coerceAtLeast(0))
                            if (idx < tabPositions.size) {
                                TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(tabPositions[idx]),
                                    height = 3.dp,
                                    color = tabIndicatorColor,
                                )
                            }
                        },
                        divider = {
                            HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.6f))
                        },
                        tabs = tabsContent,
                    )
                } else {
                    TabRow(
                        selectedTabIndex = safeSelectedIdx,
                        containerColor = SubcolabColors.Obsidian,
                        contentColor = tabIndicatorColor,
                        indicator = { tabPositions ->
                            val idx = safeSelectedIdx.coerceIn(0, (tabPositions.size - 1).coerceAtLeast(0))
                            if (idx < tabPositions.size) {
                                TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(tabPositions[idx]),
                                    height = 3.dp,
                                    color = tabIndicatorColor,
                                )
                            }
                        },
                        divider = {
                            HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.6f))
                        },
                        tabs = tabsContent,
                    )
                }
            }
        },
        bottomBar = {
            if (musicState.isActiveSession) {
                MusicMiniPlayerBar(
                    musicState = musicState,
                    livePositionMsFlow = liveMusicPositionMsFlow,
                    onTogglePlayPause = onToggleMusicPlayPause,
                    onNext = onNextMusic,
                    onStop = onStopMusic,
                    onOpenNowPlaying = {
                        nowPlayingInitialTab = 0
                        coroutineScope.launch {
                            sheetReveal.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 360f))
                        }
                    },
                    onVerticalDragDeltaPx = { deltaY ->
                        coroutineScope.launch {
                            sheetReveal.snapTo((sheetReveal.value - deltaY / sheetMaxHeightPx).coerceIn(0f, 1f))
                        }
                    },
                    onVerticalDragEnd = {
                        coroutineScope.launch {
                            if (sheetReveal.value > 0.14f) {
                                sheetReveal.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 360f))
                            } else {
                                sheetReveal.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 380f))
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            key = { page -> pages.getOrElse(page) { PagerDestination.General }.stableKey },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            when (val dest = pages.getOrNull(page)) {
                PagerDestination.CancelledError -> CanceledErrorTabContent(
                    packs = cancelledOrErrorPacks,
                    onClearAll = onClearCancelledPacks,
                    onResumeFailedPack = onResumeFailedPack,
                )

                PagerDestination.Ffmpeg -> FfmpegActiveTabContent(
                    jobState = ffmpegJobState,
                    onCancelJob = onCancelFfmpegJob,
                    onDismissError = onDismissFfmpegError,
                    onOpenEditor = onOpenFfmpegEditorFromTab,
                )

                PagerDestination.General -> GeneralTabContent(
                    urlInput = urlInput,
                    selectedLang = selectedLang,
                    selectedLocalVideoUri = selectedLocalVideoUri,
                    selectedLocalVideoName = selectedLocalVideoName,
                    clipDraft = clipDraft,
                    jobState = jobState,
                    authState = authState,
                    settings = settings,
                    customModels = customModels,
                    libraryPrefs = libraryPrefs,
                    lastCrashText = lastCrashText,
                    isRunning = isRunning,
                    completedVideoCount = videoPacks.size,
                    onUrlChange = onUrlChange,
                    onSelectLang = onSelectLang,
                    onClipDraftChange = onClipDraftChange,
                    onOpenAllLanguages = {
                        languagePickerTargetForPack = null
                        showLanguagePickerDialog = true
                    },
                    onStartWatchNowJob = onStartWatchNowJob,
                    onStartDownloadJob = onStartDownloadJob,
                    onStartDirectVideoJob = onStartDirectVideoJob,
                    onStartDirectAudioJob = onStartDirectAudioJob,
                    onStartDirectVideoJobTo = onStartDirectVideoJobTo,
                    onStartDirectAudioJobTo = onStartDirectAudioJobTo,
                    videoFolders = videoFolders,
                    podcastFolders = podcastFolders,
                    onSetAudioDownloadDestination = onSetAudioDownloadDestination,
                    onSetVideoDownloadDestination = onSetVideoDownloadDestination,
                    formatProbeState = formatProbeState,
                    onProbeFormats = onProbeFormats,
                    onSetProcessingEngine = onSetProcessingEngine,
                    onSetSubtitleQualityMode = onSetSubtitleQualityMode,
                    onSetTranscribeModel = onSetTranscribeModel,
                    onSetTranslateModel = onSetTranslateModel,
                    onPickLocalVideo = { localVideoPicker.launch(arrayOf("video/*", "audio/*")) },
                    onClearLocalVideo = onClearLocalVideo,
                    onStartLocalVideoJob = onStartLocalVideoJob,
                    onPrepareNewLink = onPrepareNewLink,
                    onCancelJob = onCancelJob,
                    onSkipCurrentJob = onSkipCurrentJob,
                    onCancelAllJobs = onCancelAllJobs,
                    onStopT4Gpu = onStopT4Gpu,
                    onOpenPlayer = onOpenPlayer,
                    onOpenSettings = onOpenSettings,
                    onOpenColabAuthSettings = onOpenColabAuthSettings,
                    onOpenDebugLogs = onOpenDebugLogs,
                    onDownloadLogsTxt = onDownloadLogsTxt,
                    onPasteClipboard = {
                        clipboard.getText()?.text?.let { pasted ->
                            onUrlChange(UrlUnwrapper.extractAndUnwrap(pasted))
                        }
                    },
                    onDismissLastCrash = onDismissLastCrash,
                    onDismissQuickTips = onDismissQuickTips,
                    onDismissBannerEvent = onDismissBannerEvent,
                    onRemoveQueuedJob = onRemoveQueuedJob,
                    onSwitchToQueuedOffer = onSwitchToQueuedOffer,
                    onCancelQueuedOffer = onCancelQueuedOffer,
                    onJumpToDownloads = {
                        navigateToTab(
                            if (jobState.mode == WorkflowMode.DIRECT_AUDIO_ONLY) MainTab.AUDIO else MainTab.VIDEOS,
                        )
                    },
                    onOpenBatchList = { showBatchListSheet = true },
                )

                PagerDestination.Videos -> VideosTabContent(
                    savedPacks = videoPacks,
                    videoFolders = videoFolders,
                    activePackId = jobState.activePackId,
                    highlightedPackId = highlightedVideoPackId,
                    isVaultUnlocked = isVaultUnlocked,
                    isRunning = isRunning,
                    isSingleJobRunning = isSingleJobRunning,
                    isColabBusy = effectiveColabBusy,
                    activeLocalDownloadPackId = effectiveLocalDownloadPackId,
                    jobStatusText = jobState.translationProgressText ?: jobState.saveStatusText ?: jobState.statusMessage,
                    batchSubtitleState = batchSubtitleState,
                    isSelectMode = isBatchSelectMode,
                    selectedPackIds = selectedBatchPackIds,
                    onEnterSelectMode = { initialPackId ->
                        isBatchSelectMode = true
                        if (!initialPackId.isNullOrBlank()) {
                            selectedBatchPackIds = selectedBatchPackIds + initialPackId
                        }
                    },
                    onExitSelectMode = {
                        isBatchSelectMode = false
                        selectedBatchPackIds = emptySet()
                    },
                    onToggleSelectPack = { packId ->
                        selectedBatchPackIds = if (packId in selectedBatchPackIds) {
                            selectedBatchPackIds - packId
                        } else {
                            selectedBatchPackIds + packId
                        }
                    },
                    onSelectAllPacks = {
                        selectedBatchPackIds = videoPacks.mapTo(LinkedHashSet(videoPacks.size)) { it.effectiveId }
                    },
                    onClearPackSelection = {
                        selectedBatchPackIds = emptySet()
                    },
                    onOpenBatchSubtitleOptions = {
                        val orderedSelectedIds = selectedBatchPackIds.filter { id ->
                            videoPacks.any { it.effectiveId == id }
                        }
                        if (orderedSelectedIds.isNotEmpty()) {
                            batchOptionsDialogPackIds = orderedSelectedIds
                        }
                    },
                    onSkipCurrentBatchItem = onSkipCurrentBatchSubtitleItem,
                    onCancelBatch = onCancelBatchSubtitles,
                    onRetryFailedBatch = {
                        val retried = onRetryFailedBatchSubtitles()
                        if (!retried) {
                            Toast.makeText(
                                context,
                                "Finish or cancel the active job before retrying.",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    onDismissBatchBanner = onDismissBatchSubtitleBanner,
                    isColabSignedIn = authState.isSignedIn,
                    onOpenColabAuthSettings = onOpenColabAuthSettings,
                    onEnsurePackThumbnail = onEnsurePackThumbnail,
                    onRenamePack = { pack -> renameDialogPack = pack },
                    onClickVideo = { pack ->
                        if (pack.hasVideo) {
                            if (!pack.isLocalVideo) {
                                videoResolutionDialogPack = pack
                            }
                        } else if (!pack.isLocalVideo) {
                            onRedownloadPackVideo(pack.effectiveId, settings.defaultVideoMaxHeight)
                        }
                    },
                    onClickSubtitles = { pack ->
                        subtitleOptionsDialogPack = pack
                    },
                    onPlayPack = { pack -> onPlaySavedPack(pack.effectiveId) },
                    onExtractAudioPack = { pack ->
                        Toast.makeText(context, "Extracting audio from ${pack.displayName}...", Toast.LENGTH_SHORT).show()
                        onExtractAudioFromVideoPack(pack.effectiveId) { res ->
                            res.onSuccess {
                                Toast.makeText(context, "Audio extracted and added to Audio tab.", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Failed to extract audio.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onHidePack = { pack ->
                        if (!hasCustomVaultPin()) {
                            pendingHideVaultPinPack = pack
                        } else {
                            onHideVideoPackToVault(pack.effectiveId) { res ->
                                res.onSuccess {
                                    Toast.makeText(context, "Moved \"${pack.displayName}\" to Hidden Video Vault.", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "Failed to hide video.", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    onUnhidePack = { pack ->
                        onUnhideVideoPackFromVault(pack.effectiveId) { res ->
                            res.onSuccess {
                                Toast.makeText(context, "Restored \"${pack.displayName}\" to Videos & Movies/SUBCOLAB.", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Failed to restore video.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onLockVault = {
                        onLockVault()
                        Toast.makeText(context, "Hidden Video Vault locked.", Toast.LENGTH_SHORT).show()
                    },
                    onDeletePack = { pack -> deleteDialogPack = pack },
                    onCancelJob = onCancelJob,
                    podcastKeys = libraryPrefs.podcastKeys,
                    onTogglePodcastPack = onToggleVideoPackPodcast,
                    onOpenInFfmpegEditor = onOpenVideoInFfmpegEditor,
                    onOpenMultipleInFfmpegEditor = { selected ->
                        isBatchSelectMode = false
                        selectedBatchPackIds = emptySet()
                        onOpenMultipleVideosInFfmpegEditor(selected)
                    },
                    onCreateVideoFolder = onCreateVideoFolder,
                    onRenameVideoFolder = onRenameVideoFolder,
                    onMoveVideoFolder = onMoveVideoFolder,
                    onDeleteVideoFolder = onDeleteVideoFolder,
                    onAddItemsToVideoFolder = onAddItemsToVideoFolder,
                    onRemoveItemFromVideoFolder = onRemoveItemFromVideoFolder,
                    onSetItemVideoFolders = onSetItemVideoFolders,
                    podcastFolders = podcastFolders,
                    initialActiveFolderId = ColdLaunchStateResolver.restoreFolderId(
                        libraryPrefs.coldLaunchState.lastVideosFolderId,
                        videoFolders,
                    ),
                    onActiveFolderChanged = { folderId ->
                        onUpdateColdLaunchState { cur -> cur.copy(lastVideosFolderId = folderId) }
                    },
                    videosListState = videosListState,
                    onMoveVideoPackToDestination = onMoveVideoPackToDestination,
                    onCreatePodcastFolder = onCreatePodcastFolder,
                    onImportVideoUris = onImportLocalVideosIntoFolder,
                )

                PagerDestination.Audiobooks -> AudiobooksTabContent(
                    audiobooks = libraryPrefs.audiobooks,
                    settings = libraryPrefs.audiobookSettings,
                    stats = libraryPrefs.audiobookStats,
                    musicState = musicState,
                    livePositionMsFlow = liveMusicPositionMsFlow,
                    videoFolders = videoFolders,
                    podcastFolders = podcastFolders,
                    onImportAudiobooks = onImportAudiobooks,
                    onPlayAudiobook = onPlayAudiobook,
                    onTogglePlayPause = onToggleMusicPlayPause,
                    onSeekTo = onSeekMusic,
                    onSeekBy = onSeekMusicBy,
                    onSetBookSpeed = onSetAudiobookSpeed,
                    onSetSleepTimer = onSetAudiobookSleepTimer,
                    onSetVolumeBoostEnabled = onSetAudiobookVolumeBoost,
                    onUndoJump = onUndoAudiobookJump,
                    onUpdateSettings = onUpdateAudiobookSettings,
                    onReorderChapters = onReorderAudiobookChapters,
                    onRemoveChapter = onRemoveAudiobookChapter,
                    onMarkCompleted = onMarkAudiobookCompleted,
                    onResetProgress = onResetAudiobookProgress,
                    onMoveAudiobookToDestination = onMoveAudiobookToDestination,
                    onCreatePodcastFolder = onCreatePodcastFolder,
                    onDeleteAudiobook = onDeleteAudiobook,
                    onBackfillAudiobookMetadata = onBackfillAudiobookMetadata,
                    audiobookSyncJobState = audiobookSyncJobState,
                    onAttachAudiobookEbook = onAttachAudiobookEbook,
                    onRemoveAudiobookEbook = onRemoveAudiobookEbook,
                    onUpdateAudiobookEntry = onUpdateAudiobookEntry,
                    onStartAudiobookSync = onStartAudiobookSync,
                    onCancelAudiobookSync = onCancelAudiobookSync,
                    globalKeepScreenAwake = keepScreenAwake,
                )

                PagerDestination.Podcasts -> PodcastsTabContent(
                    audioTracks = audioTracks,
                    videoPodcastTracks = videoPodcastTracks,
                    podcastFolders = podcastFolders,
                    videoFolders = videoFolders,
                    initialActiveFolderId = ColdLaunchStateResolver.restoreFolderId(
                        libraryPrefs.coldLaunchState.lastPodcastsFolderId,
                        podcastFolders,
                    ),
                    onActiveFolderChanged = { folderId ->
                        onUpdateColdLaunchState { cur -> cur.copy(lastPodcastsFolderId = folderId) }
                    },
                    podcastResumeStates = podcastResumeStates,
                    podcastPositionsMs = podcastPositionsMs,
                    podcastPlaybackSpeed = libraryPrefs.podcastPlaybackSpeed,
                    musicState = musicState,
                    livePositionMsFlow = liveMusicPositionMsFlow,
                    trackLyricsStates = trackLyricsStates,
                    audioScanStatus = audioScanStatus,
                    isDownloadJobRunning = isRunning,
                    activeRunningPackId = jobState.activePackId?.takeIf { isRunning },
                    onPlayTrack = onPlayAudioTrack,
                    onTogglePlayPause = onToggleMusicPlayPause,
                    onPlayNext = onPlayNextAudio,
                    onAddToQueue = onAddAudioToQueue,
                    onDownloadVideoForPack = onDownloadVideoForAudioTrack,
                    onEditTrackMetadata = onEditAudioTrackMetadata,
                    onDeleteTrack = onDeleteAudioTrack,
                    onResolveLyricsQuery = onResolveLyricsQuery,
                    onLoadTrackLyricsState = onLoadTrackLyricsState,
                    onSearchLyricsOnline = onSearchLyricsOnline,
                    onSetActiveLyricsVariant = onSetActiveLyricsVariant,
                    onGenerateWhisperLyrics = onGenerateWhisperLyrics,
                    onGeneratePodcastTurboTranscript = onGeneratePodcastTurboTranscript,
                    onStopWhisperLyrics = onStopWhisperLyrics,
                    onDeleteTrackLyrics = onDeleteTrackLyrics,
                    onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
                    onRemoveFromPodcasts = onRemoveTrackFromPodcasts,
                    onHideTrack = onHideAudioTrack,
                    onMarkAsPlayed = onMarkPodcastAsPlayed,
                    onResetProgress = onResetPodcastProgress,
                    onSetPodcastSpeed = onSetPodcastPlaybackSpeed,
                    transcriptFontFamily = libraryPrefs.transcriptFontFamily,
                    transcriptTextSizeSp = libraryPrefs.transcriptTextSizeSp,
                    onSetTranscriptFontFamily = onSetTranscriptFontFamily,
                    onSetTranscriptTextSizeSp = onSetTranscriptTextSizeSp,
                    onExportTranscriptTxt = onExportTranscriptTxt,
                    onOpenNowPlayingSheet = { tabIdx ->
                        nowPlayingInitialTab = tabIdx
                        coroutineScope.launch {
                            sheetReveal.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 360f))
                        }
                    },
                    onBrowseAudioTab = {
                        navigateToTab(MainTab.AUDIO)
                    },
                    onRescanAudio = onRescanAudioLibrary,
                    onPlayVideoPodcast = onPlayVideoPodcast,
                    onOpenInFfmpegEditor = onOpenAudioInFfmpegEditor,
                    onOpenMultipleInFfmpegEditor = onOpenMultipleAudiosInFfmpegEditor,
                    onCreatePodcastFolder = onCreatePodcastFolder,
                    onRenamePodcastFolder = onRenamePodcastFolder,
                    onMovePodcastFolder = onMovePodcastFolder,
                    onDeletePodcastFolder = onDeletePodcastFolder,
                    onAddItemsToPodcastFolder = onAddItemsToPodcastFolder,
                    onRemoveItemFromPodcastFolder = onRemoveItemFromPodcastFolder,
                    onSetItemPodcastFolders = onSetItemPodcastFolders,
                    onMoveTrackToDestination = onMoveTrackToDestination,
                    onCreateVideoFolder = onCreateVideoFolder,
                    onImportPodcastUris = onImportPodcastUrisIntoFolder,
                )

                is PagerDestination.Audio, null -> AudioPlayerTabContent(
                    audioTracks = audioTracks,
                    recentTracks = recentAudioTracks,
                    playlists = jobState.playlists,
                    podcastFolders = podcastFolders,
                    videoFolders = videoFolders,
                    onMoveTrackToDestination = onMoveTrackToDestination,
                    onCreatePodcastFolder = onCreatePodcastFolder,
                    musicState = musicState,
                    trackLyricsStates = trackLyricsStates,
                    audioScanStatus = audioScanStatus,
                    isDownloadJobRunning = isRunning,
                    activeRunningPackId = jobState.activePackId?.takeIf { isRunning },
                    onPlayTrack = onPlayAudioTrack,
                    onPlayAllTracks = onPlayAllAudioTracks,
                    onPlayNext = onPlayNextAudio,
                    onAddToQueue = onAddAudioToQueue,
                    onDownloadVideoForPack = onDownloadVideoForAudioTrack,
                    onEditTrackMetadata = onEditAudioTrackMetadata,
                    onDeleteTrack = onDeleteAudioTrack,
                    onCreatePlaylist = onCreatePlaylist,
                    onRenamePlaylist = onRenamePlaylist,
                    onDeletePlaylist = onDeletePlaylist,
                    onAddTrackToPlaylist = onAddTrackToPlaylist,
                    onAddTracksToPlaylist = onAddTracksToPlaylist,
                    onRemoveTrackFromPlaylist = onRemoveTrackFromPlaylist,
                    onResolveLyricsQuery = onResolveLyricsQuery,
                    onLoadTrackLyricsState = onLoadTrackLyricsState,
                    onSearchLyricsOnline = onSearchLyricsOnline,
                    onSetActiveLyricsVariant = onSetActiveLyricsVariant,
                    onGenerateWhisperLyrics = onGenerateWhisperLyrics,
                    onStopWhisperLyrics = onStopWhisperLyrics,
                    onDeleteTrackLyrics = onDeleteTrackLyrics,
                    onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
                    onMoveToPodcasts = onMoveTrackToPodcasts,
                    onRemoveFromPodcasts = onRemoveTrackFromPodcasts,
                    onRemoveFromRecent = onRemoveTrackFromRecent,
                    onHideTrack = onHideAudioTrack,
                    onToggleShuffleAndPlayAll = { tracks ->
                        if (!musicState.isShuffle) onToggleMusicShuffle()
                        onPlayAudioTrack(tracks.random(), tracks)
                    },
                    onOpenNowPlayingSheet = { tabIdx ->
                        nowPlayingInitialTab = tabIdx
                        coroutineScope.launch {
                            sheetReveal.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 360f))
                        }
                    },
                    onOpenSettingsForFolders = onOpenSettings,
                    onRescanAudio = onRescanAudioLibrary,
                    onOpenInFfmpegEditor = onOpenAudioInFfmpegEditor,
                    onOpenMultipleInFfmpegEditor = onOpenMultipleAudiosInFfmpegEditor,
                    browseMode = (dest as? PagerDestination.Audio)?.mode ?: AudioBrowseMode.RECENT,
                    uiState = audioTabUiState,
                    topHeaderPadding = audioHeaderTopPadding,
                    onNavigateToMode = { mode ->
                        navigateToDestination(PagerDestination.Audio(mode))
                    },
                )
            }
        }

            AudioSubTabHeaderOverlay(
                pagerState = pagerState,
                pages = pages,
                uiState = audioTabUiState,
                onHeightMeasuredPx = { heightPx ->
                    if (heightPx != audioHeaderHeightPx) {
                        audioHeaderHeightPx = heightPx
                    }
                },
                onSelectSubTab = { mode ->
                    navigateToDestination(PagerDestination.Audio(mode))
                },
                onAddMusicClick = {
                    audioAddMusicLauncher.launch(arrayOf("audio/*"))
                },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        AudioTabDialogs(
            uiState = audioTabUiState,
            audioTracks = audioTracks,
            playlists = jobState.playlists,
            trackLyricsStates = trackLyricsStates,
            onNavigateToMode = { mode ->
                navigateToDestination(PagerDestination.Audio(mode))
            },
            onCreatePlaylist = onCreatePlaylist,
            onRenamePlaylist = onRenamePlaylist,
            onAddTrackToPlaylist = onAddTrackToPlaylist,
            onAddTracksToPlaylist = onAddTracksToPlaylist,
            onEditTrackMetadata = onEditAudioTrackMetadata,
            onDeleteTrack = onDeleteAudioTrack,
            onResolveLyricsQuery = onResolveLyricsQuery,
            onLoadTrackLyricsState = onLoadTrackLyricsState,
            onSearchLyricsOnline = onSearchLyricsOnline,
            onSetActiveLyricsVariant = onSetActiveLyricsVariant,
            onGenerateWhisperLyrics = onGenerateWhisperLyrics,
            onStopWhisperLyrics = onStopWhisperLyrics,
            onDeleteTrackLyrics = onDeleteTrackLyrics,
            onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
            transcriptFontFamily = libraryPrefs.transcriptFontFamily,
            transcriptTextSizeSp = libraryPrefs.transcriptTextSizeSp,
            onSetTranscriptFontFamily = onSetTranscriptFontFamily,
            onSetTranscriptTextSizeSp = onSetTranscriptTextSizeSp,
            onExportTranscriptTxt = onExportTranscriptTxt,
            podcastFolders = podcastFolders,
            videoFolders = videoFolders,
            onMoveTrackToDestination = onMoveTrackToDestination,
            onCreatePodcastFolder = onCreatePodcastFolder,
        )
    }

        if (musicState.isActiveSession && sheetReveal.value > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f * sheetReveal.value)),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - sheetReveal.value) * sheetMaxHeightPx
                    },
            ) {
                NowPlayingSheetDialog(
                    musicState = musicState,
                    livePositionMsFlow = liveMusicPositionMsFlow,
                    trackLyricsStates = trackLyricsStates,
                    initialTab = nowPlayingInitialTab,
                    sheetRevealFraction = sheetReveal.value,
                    onDragSheetDeltaPx = { deltaY ->
                        coroutineScope.launch {
                            sheetReveal.snapTo((sheetReveal.value - deltaY / sheetMaxHeightPx).coerceIn(0f, 1f))
                        }
                    },
                    onDragSheetEnd = {
                        coroutineScope.launch {
                            if (sheetReveal.value < 0.78f) {
                                sheetReveal.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 380f))
                            } else {
                                sheetReveal.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 360f))
                            }
                        }
                    },
                    onDismiss = {
                        coroutineScope.launch {
                            sheetReveal.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 380f))
                        }
                    },
                    onTogglePlayPause = onToggleMusicPlayPause,
                    onSeekTo = onSeekMusic,
                    onSeekBy = onSeekMusicBy,
                    onNext = onNextMusic,
                    onPrevious = onPrevMusic,
                    onToggleShuffle = onToggleMusicShuffle,
                    onCycleRepeat = onCycleMusicRepeat,
                    onSetSpeed = onSetMusicSpeed,
                    onStop = onStopMusic,
                    onJumpToQueueIndex = onJumpToQueueIndex,
                    onMoveQueueItem = onMoveQueueItem,
                    onRemoveQueueItem = onRemoveQueueItem,
                    onResolveLyricsQuery = onResolveLyricsQuery,
                    onLoadTrackLyricsState = onLoadTrackLyricsState,
                    onSearchLyricsOnline = onSearchLyricsOnline,
                    onSetActiveLyricsVariant = onSetActiveLyricsVariant,
                    onGenerateWhisperLyrics = onGenerateWhisperLyrics,
                    onGeneratePodcastTurboTranscript = onGeneratePodcastTurboTranscript,
                    onStopWhisperLyrics = onStopWhisperLyrics,
                    onDeleteTrackLyrics = onDeleteTrackLyrics,
                    onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
                    transcriptFontFamily = libraryPrefs.transcriptFontFamily,
                    transcriptTextSizeSp = libraryPrefs.transcriptTextSizeSp,
                    onSetTranscriptFontFamily = onSetTranscriptFontFamily,
                    onSetTranscriptTextSizeSp = onSetTranscriptTextSizeSp,
                    onExportTranscriptTxt = onExportTranscriptTxt,
                    audiobooks = libraryPrefs.audiobooks,
                    audiobookSyncJobState = audiobookSyncJobState,
                    onAttachAudiobookEbook = onAttachAudiobookEbook,
                    onRemoveAudiobookEbook = onRemoveAudiobookEbook,
                    onUpdateAudiobookEntry = onUpdateAudiobookEntry,
                    onStartAudiobookSync = onStartAudiobookSync,
                    onCancelAudiobookSync = onCancelAudiobookSync,
                    globalKeepScreenAwake = keepScreenAwake,
                )
            }
        }
    }

    // Video Resolution Picker Dialog (triggered when clicking Lit Video badge)
    videoResolutionDialogPack?.let { targetPack ->
        VideoResolutionDialog(
            pack = targetPack,
            defaultMaxHeight = settings.defaultVideoMaxHeight,
            isRunning = isRunning,
            onDismiss = { videoResolutionDialogPack = null },
            onStartDownload = { resHeight ->
                onRedownloadPackVideo(targetPack.effectiveId, resHeight)
                videoResolutionDialogPack = null
            },
        )
    }

    if (showBatchListSheet) {
        val existingTitlesLower = remember(audioTracks, jobState.savedPacks) {
            buildSet {
                audioTracks.forEach { tr ->
                    val n = tr.title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
                    if (n.length >= 6) add(n)
                }
                jobState.savedPacks.forEach { pk ->
                    val n = pk.displayName.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
                    if (n.length >= 6) add(n)
                }
            }
        }
        val existingUrlsLower = remember(audioTracks, jobState.savedPacks) {
            buildSet {
                audioTracks.mapNotNull { it.sourceUrl?.trim()?.lowercase() }.filter { it.isNotBlank() }.forEach { add(it) }
                jobState.savedPacks.map { it.sourceUrl.trim().lowercase() }.filter { it.startsWith("http") }.forEach { add(it) }
            }
        }
        BatchListSheetDialog(
            existingTitlesLower = existingTitlesLower,
            existingUrlsLower = existingUrlsLower,
            defaultVideoMaxHeight = settings.defaultVideoMaxHeight,
            onEnqueueDownloadUrl = onEnqueueBatchUrl,
            onPlayDownloadedItem = { _, mode ->
                showBatchListSheet = false
                navigateToTab(
                    if (mode == com.subcolab.android.media.BatchOutputMode.AUDIO) MainTab.AUDIO else MainTab.VIDEOS,
                )
            },
            onDismiss = { showBatchListSheet = false },
        )
    }

    // Rename Downloaded Pack Dialog (updates display name + MediaStore / disk filenames)
    renameDialogPack?.let { targetPack ->
        RenameDownloadedPackDialog(
            pack = targetPack,
            onDismiss = { renameDialogPack = null },
            onConfirmRename = { newName ->
                onRenameSavedPack(targetPack.effectiveId, newName)
                renameDialogPack = null
            },
        )
    }

    // Subtitle Options / Improve Dialog (single video or batch multi-video)
    subtitleOptionsDialogPack?.let { targetPack ->
        SubtitleOptionsDialog(
            pack = targetPack,
            batchCount = 1,
            customModels = customModels,
            whisperJavUnlocked = settings.whisperJavUnlocked,
            whisperJavVersion = settings.whisperJavVersion,
            defaultSourceLang = settings.defaultSourceLang,
            defaultCleanAudio = settings.cleanAudio,
            defaultVocalBoost = settings.defaultVocalBoost,
            defaultIncludeOriginal = settings.defaultIncludeOriginalSubs,
            defaultHighPrecisionBeam = settings.defaultHighPrecisionBeam,
            defaultTranscribeModelId = settings.transcribeModelId.ifBlank { settings.modelId },
            defaultTranslateModelId = settings.translateModelId,
            defaultQualityMode = settings.subtitleQualityMode,
            isRunning = isRunning,
            onDismiss = { subtitleOptionsDialogPack = null },
            onPickAllLanguages = { setter ->
                languagePickerTargetForPack = setter
                showLanguagePickerDialog = true
            },
            onStartRetranslate = { options ->
                onRetranslatePackSubtitles(targetPack.effectiveId, options)
                subtitleOptionsDialogPack = null
            },
        )
    }

    batchOptionsDialogPackIds?.let { targetPackIds ->
        if (targetPackIds.isNotEmpty()) {
            SubtitleOptionsDialog(
                pack = null,
                batchCount = targetPackIds.size,
                customModels = customModels,
                whisperJavUnlocked = settings.whisperJavUnlocked,
                whisperJavVersion = settings.whisperJavVersion,
                defaultSourceLang = settings.defaultSourceLang,
                defaultCleanAudio = settings.cleanAudio,
                defaultVocalBoost = settings.defaultVocalBoost,
                defaultIncludeOriginal = settings.defaultIncludeOriginalSubs,
                defaultHighPrecisionBeam = settings.defaultHighPrecisionBeam,
                defaultTranscribeModelId = settings.transcribeModelId.ifBlank { settings.modelId },
                defaultTranslateModelId = settings.translateModelId,
                defaultQualityMode = settings.subtitleQualityMode,
                isRunning = isRunning,
                onDismiss = { batchOptionsDialogPackIds = null },
                onPickAllLanguages = { setter ->
                    languagePickerTargetForPack = setter
                    showLanguagePickerDialog = true
                },
                onStartRetranslate = { options ->
                    val started = onStartBatchSubtitles(targetPackIds, options)
                    if (started) {
                        batchOptionsDialogPackIds = null
                        isBatchSelectMode = false
                        selectedBatchPackIds = emptySet()
                        Toast.makeText(
                            context,
                            "Started batch subtitles for ${targetPackIds.size} video${if (targetPackIds.size == 1) "" else "s"}.",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        Toast.makeText(
                            context,
                            "Finish or cancel the active job before starting a batch.",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
    }

    pendingHideVaultPinPack?.let { targetPack ->
        CreateVaultPinBeforeHideDialog(
            videoTitle = targetPack.displayName,
            onDismiss = { pendingHideVaultPinPack = null },
            onConfirmPinAndHide = { newPin ->
                val ok = onSetupVaultPinAndUnlock(newPin)
                if (ok) {
                    val packToHide = targetPack
                    pendingHideVaultPinPack = null
                    onLockVault()
                    onHideVideoPackToVault(packToHide.effectiveId) { res ->
                        res.onSuccess {
                            Toast.makeText(context, "PIN saved & \"${packToHide.displayName}\" hidden in Vault.", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Failed to hide video.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                ok
            },
        )
    }

    deleteDialogPack?.let { targetPack ->
        var alsoDeleteFromStorage by remember(targetPack.effectiveId) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { deleteDialogPack = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Delete Video", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Remove \"${targetPack.displayName}\" from SUBCOLAB's library?",
                        color = SubcolabColors.TextPrimary,
                        fontSize = 13.sp,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { alsoDeleteFromStorage = !alsoDeleteFromStorage }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = alsoDeleteFromStorage,
                            onCheckedChange = { alsoDeleteFromStorage = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = SubcolabColors.DangerRed,
                                checkmarkColor = Color.White,
                            ),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Also delete original file from device storage (local drive)",
                            color = SubcolabColors.TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = when {
                            alsoDeleteFromStorage && targetPack.hasSubtitles ->
                                "Original video and external subtitle files (.ass) will be permanently deleted from device storage."
                            alsoDeleteFromStorage ->
                                "Original video file will be permanently deleted from device storage."
                            else ->
                                "Original file on device storage will be kept."
                        },
                        color = if (alsoDeleteFromStorage) SubcolabColors.DangerRed else SubcolabColors.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = targetPack.effectiveId
                        val delDevice = alsoDeleteFromStorage
                        deleteDialogPack = null
                        onDeleteSavedPack(id, delDevice)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.DangerRed,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogPack = null }) {
                    Text("Cancel", color = SubcolabColors.TextSecondary)
                }
            },
        )
    }

    activeInAppPickerPromptName?.let { fileName ->
        AlertDialog(
            onDismissRequest = { activeInAppPickerPromptName = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Pick Video via SUBCOLAB", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "\"$fileName\" was shared with temporary access that expires when the external app closes. " +
                        "To play and subtitle this video in its original folder without copying it, please select it using SUBCOLAB's in-app picker.",
                    color = SubcolabColors.TextPrimary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        activeInAppPickerPromptName = null
                        localVideoPicker.launch(arrayOf("video/*", "audio/*"))
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.GpuCyan,
                        contentColor = Color.Black,
                    ),
                ) {
                    Text("Pick File", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { activeInAppPickerPromptName = null }) {
                    Text("Cancel", color = SubcolabColors.TextSecondary)
                }
            },
        )
    }

    // Searchable / Free-Text Whisper Language Selector Dialog (~99 languages)
    if (showLanguagePickerDialog) {
        var searchQuery by remember { mutableStateOf("") }
        val filtered = remember(searchQuery) { WhisperLanguages.search(searchQuery) }
        val targetCallback = languagePickerTargetForPack ?: onSelectLang

        Dialog(onDismissRequest = { showLanguagePickerDialog = false }) {
            Surface(
                color = SubcolabColors.SurfaceDark,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Whisper Source Language",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Type language name or ISO code (e.g. es, fr, yue)") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SubcolabColors.GpuCyan,
                            unfocusedBorderColor = SubcolabColors.BorderSubtle,
                            focusedTextColor = SubcolabColors.TextPrimary,
                            unfocusedTextColor = SubcolabColors.TextPrimary,
                        ),
                    )

                    if (searchQuery.isNotBlank()) {
                        TextButton(
                            onClick = {
                                targetCallback(searchQuery.trim())
                                showLanguagePickerDialog = false
                            },
                        ) {
                            Text(
                                text = "Use custom Whisper code/name: \"${searchQuery.trim()}\"",
                                color = SubcolabColors.SubtitleYellow,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                        items(filtered) { lang ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        targetCallback(lang.code)
                                        showLanguagePickerDialog = false
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = lang.name,
                                    color = SubcolabColors.TextPrimary,
                                    fontSize = 14.sp,
                                )
                                Surface(
                                    color = SubcolabColors.SurfaceElevated,
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = lang.code,
                                        color = SubcolabColors.GpuCyan,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.4f))
                        }
                    }
                }
            }
        }
    }

    if (showAboutDialog) {
        Dialog(onDismissRequest = { showAboutDialog = false }) {
            Surface(
                color = SubcolabColors.CardSurface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, SubcolabColors.WarmBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SubcolabColors.SagePrimary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.ClosedCaption,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SUBCOLAB",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "v2.0",
                                color = SubcolabColors.SagePrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        IconButton(onClick = { showAboutDialog = false }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = SubcolabColors.TextSecondary,
                            )
                        }
                    }
                    Text(
                        text = "Live AI video translation powered by Whisper large-v3 on Google Colab T4 & libmpv.",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                    HorizontalDivider(color = SubcolabColors.WarmBorder)
                    Text(
                        text = "Created by: 22-db-22",
                        color = SubcolabColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Surface(
                        color = SubcolabColors.SkyContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching {
                                    uriHandler.openUri("https://github.com/22-db-22/SUBCOLAB")
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "github.com/22-db-22/SUBCOLAB",
                                color = SubcolabColors.SkyTextStrong,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open GitHub",
                                tint = SubcolabColors.SkyTextStrong,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(
                        text = "Based on & inspired by OpenScribe Colab workflow by Faisal Saddique (MIT). Credits: OpenAI Whisper, faster-whisper, google-colab-cli, libmpv, youtubedl-android.",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeDismissibleBanner(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.StartToEnd || value == SwipeToDismissBoxValue.EndToStart) {
                onDismiss()
                true
            } else {
                false
            }
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
        backgroundContent = {},
        content = { content() },
    )
}

private enum class GeneralActionMode {
    SUBTITLES,
    DIRECT_MEDIA,
}

private data class GeneralQuickLangChip(
    val code: String,
    val label: String,
    val weight: Float,
)

private val GENERAL_QUICK_LANG_CHIPS = listOf(
    GeneralQuickLangChip("auto", "Auto", 0.78f),
    GeneralQuickLangChip("zh", "Chinese", 1.06f),
    GeneralQuickLangChip("ko", "Korean", 1.00f),
    GeneralQuickLangChip("ja", "Japanese", 1.16f),
)

private val GENERAL_DEFAULT_VIDEO_OPTIONS = VideoFormatTier.entries.map { tier ->
    VideoFormatOption(tier = tier, actualHeight = tier.maxHeight, hintText = null)
}

private data class GeneralAudioQualityChip(
    val pref: AudioQualityPreference,
    val label: String,
)

private val GENERAL_AUDIO_QUALITY_CHIPS = listOf(
    GeneralAudioQualityChip(AudioQualityPreference.BEST_OVERALL, "Best Audio"),
    GeneralAudioQualityChip(AudioQualityPreference.BEST_OPUS, "Best Opus"),
    GeneralAudioQualityChip(AudioQualityPreference.BEST_MP3, "Best MP3"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneralTabContent(
    urlInput: String,
    selectedLang: String,
    selectedLocalVideoUri: String?,
    selectedLocalVideoName: String?,
    clipDraft: MediaClipDraftState = MediaClipDraftState(),
    jobState: JobProgressState,
    authState: AuthUiState,
    settings: AppSettings,
    customModels: List<ColabModelRecipe> = emptyList(),
    libraryPrefs: LibraryPrefsState,
    lastCrashText: String?,
    isRunning: Boolean,
    completedVideoCount: Int,
    onUrlChange: (String) -> Unit,
    onSelectLang: (String) -> Unit,
    onClipDraftChange: ((MediaClipDraftState) -> MediaClipDraftState) -> Unit = {},
    onOpenAllLanguages: () -> Unit,
    onStartWatchNowJob: (cleanAudio: Boolean, vocalBoost: Boolean, highPrecisionBeam: Boolean) -> Unit,
    onStartDownloadJob: (cleanAudio: Boolean, vocalBoost: Boolean, highPrecisionBeam: Boolean) -> Unit,
    onStartDirectVideoJob: (maxHeight: Int) -> Unit,
    onStartDirectAudioJob: (AudioQualityPreference?) -> Unit,
    onStartDirectVideoJobTo: (maxHeight: Int, dest: MediaDownloadDestination, folderId: String?) -> Unit = { h, _, _ ->
        onStartDirectVideoJob(h)
    },
    onStartDirectAudioJobTo: (AudioQualityPreference?, MediaDownloadDestination, String?) -> Unit = { q, _, _ ->
        onStartDirectAudioJob(q)
    },
    videoFolders: List<PodcastFolder> = emptyList(),
    podcastFolders: List<PodcastFolder> = emptyList(),
    onSetAudioDownloadDestination: (MediaDownloadDestination, String?) -> Unit = { _, _ -> },
    onSetVideoDownloadDestination: (MediaDownloadDestination, String?) -> Unit = { _, _ -> },
    formatProbeState: FormatProbeUiState,
    onProbeFormats: () -> Unit,
    onSetProcessingEngine: (ProcessingEngine) -> Unit,
    onSetSubtitleQualityMode: (SubtitleQualityMode) -> Unit,
    onSetTranscribeModel: (String) -> Unit,
    onSetTranslateModel: (String) -> Unit,
    onPickLocalVideo: () -> Unit,
    onClearLocalVideo: () -> Unit,
    onStartLocalVideoJob: (cleanAudio: Boolean, vocalBoost: Boolean, highPrecisionBeam: Boolean) -> Unit,
    onPrepareNewLink: () -> Unit,
    onCancelJob: () -> Unit,
    onSkipCurrentJob: () -> Unit,
    onCancelAllJobs: () -> Unit,
    onStopT4Gpu: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenColabAuthSettings: () -> Unit = onOpenSettings,
    onOpenDebugLogs: () -> Unit,
    onDownloadLogsTxt: () -> Unit,
    onPasteClipboard: () -> Unit,
    onDismissLastCrash: () -> Unit,
    onDismissQuickTips: () -> Unit,
    onDismissBannerEvent: (String?) -> Unit,
    onRemoveQueuedJob: (queueId: String) -> Unit,
    onSwitchToQueuedOffer: (queueId: String) -> Unit,
    onCancelQueuedOffer: (queueId: String) -> Unit,
    onJumpToDownloads: () -> Unit,
    onOpenBatchList: () -> Unit = {},
) {
    val context = LocalContext.current
    var overlayBannerDismissed by remember { mutableStateOf(false) }
    var quickTipsExpanded by remember { mutableStateOf(true) }
    var fallbackDismissedKey by remember { mutableStateOf<String?>(null) }
    var visibleQueuedCount by remember { mutableIntStateOf(QueuePaginationHelpers.PAGE_SIZE) }
    var selectedActionMode by remember { mutableStateOf<GeneralActionMode?>(null) }
    var selectedDirectVideoHeight by remember { mutableIntStateOf(VideoFormatTier.BEST.maxHeight) }
    var selectedDirectAudioPref by remember(settings.audioQualityPreference) {
        mutableStateOf(settings.audioQualityPreference)
    }
    var linkCleanAudio by remember(settings.cleanAudio) { mutableStateOf(settings.cleanAudio) }
    var linkVocalBoost by remember(settings.defaultVocalBoost) { mutableStateOf(settings.defaultVocalBoost) }
    var linkHighPrecisionBeam by remember(settings.defaultHighPrecisionBeam) { mutableStateOf(settings.defaultHighPrecisionBeam) }
    LaunchedEffect(jobState.queuedJobs.size) {
        if (jobState.queuedJobs.size <= QueuePaginationHelpers.PAGE_SIZE) {
            visibleQueuedCount = QueuePaginationHelpers.PAGE_SIZE
        }
    }
    val visibleQueuedJobs = remember(jobState.queuedJobs, visibleQueuedCount) {
        QueuePaginationHelpers.sliceVisible(jobState.queuedJobs, visibleQueuedCount)
    }
    val needsOverlayPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        !runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    val currentBannerKey = jobState.bannerEventId?.takeIf { it.isNotBlank() }
        ?: "${jobState.phase}|${jobState.activePackId.orEmpty()}|${jobState.titleSlug}|${jobState.cueCount}"
    val isBannerDismissed = if (!jobState.bannerEventId.isNullOrBlank()) {
        jobState.bannerEventId in libraryPrefs.dismissedBannerIds
    } else {
        fallbackDismissedKey == currentBannerKey
    }
    val dismissCurrentJobBanner: () -> Unit = {
        if (!jobState.bannerEventId.isNullOrBlank()) {
            onDismissBannerEvent(jobState.bannerEventId)
        } else {
            fallbackDismissedKey = currentBannerKey
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Last Uncaught Crash Banner (swipe-to-dismiss)
        if (!lastCrashText.isNullOrBlank()) {
            SwipeDismissibleBanner(onDismiss = onDismissLastCrash) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SubcolabColors.DangerRed.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = SubcolabColors.DangerRed)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Previous Crash Captured",
                                color = SubcolabColors.DangerRed,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onDismissLastCrash) {
                                Text("Dismiss", color = SubcolabColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                        Text(
                            text = lastCrashText.lineSequence()
                                .firstOrNull { it.contains("Exception") || it.contains("Error") || it.startsWith("Caused by") }
                                ?: lastCrashText.lineSequence().take(2).joinToString(" "),
                            color = SubcolabColors.TextPrimary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onOpenDebugLogs,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SubcolabColors.DangerRed,
                                    contentColor = SubcolabColors.Obsidian,
                                ),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("View Crash & Logs", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onDownloadLogsTxt,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.6f)),
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, tint = SubcolabColors.TextPrimary, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Download .txt", color = SubcolabColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Colab Sign-In Banner
        if (!authState.isSignedIn && !settings.useCustomTunnel) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SubcolabColors.SubtitleYellowDark),
                border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = SubcolabColors.SubtitleYellow)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "One-Time Colab Sign-In Needed",
                            color = SubcolabColors.SubtitleYellow,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                        )
                        Text(
                            text = "Sign in with Google once in Settings to run Whisper large-v3 on a free T4 GPU.",
                            color = SubcolabColors.TextPrimary,
                            fontSize = 12.sp,
                        )
                    }
                    TextButton(onClick = onOpenColabAuthSettings) {
                        Text("Sign In", color = SubcolabColors.SubtitleYellow, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Auto-Open Over Other Apps Permission Banner (swipe-to-dismiss)
        if (needsOverlayPermission && !overlayBannerDismissed) {
            SwipeDismissibleBanner(onDismiss = { overlayBannerDismissed = true }) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SubcolabColors.SkyContainer),
                    border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = SubcolabColors.SkyTextStrong)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-Open Over Other Apps",
                                color = SubcolabColors.SkyTextStrong,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                            Text(
                                text = "Allow once so Watch Now opens automatically over Dailymotion, Bilibili, browsers, or YouTube when initial subs arrive.",
                                color = SubcolabColors.TextPrimary,
                                fontSize = 11.sp,
                            )
                        }
                        TextButton(
                            onClick = {
                                runCatching {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    context.startActivity(intent)
                                }
                            },
                        ) {
                            Text("Allow", color = SubcolabColors.SkyTextStrong, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { overlayBannerDismissed = true }) {
                            Text("Later", color = SubcolabColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Collapsible / Swipe-to-Dismiss Quick Tips Card (persisted permanently once dismissed)
        if (!settings.quickTipsDismissed) {
            SwipeDismissibleBanner(onDismiss = onDismissQuickTips) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SubcolabColors.CardSurface),
                    border = BorderStroke(1.dp, SubcolabColors.WarmBorder),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { quickTipsExpanded = !quickTipsExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = SubcolabColors.SkyContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.size(28.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Lightbulb,
                                        contentDescription = null,
                                        tint = SubcolabColors.SkyTextStrong,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Quick Tips",
                                    color = SubcolabColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                )
                                if (!quickTipsExpanded) {
                                    Text(
                                        text = "Share from Dailymotion, Bilibili, Vimeo, TikTok, or YouTube -> SUBCOLAB, or swipe in player",
                                        color = SubcolabColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (quickTipsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (quickTipsExpanded) "Collapse tips" else "Expand tips",
                                tint = SubcolabColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                            IconButton(
                                onClick = onDismissQuickTips,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss tips",
                                    tint = SubcolabColors.TextSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }

                        if (quickTipsExpanded) {
                            Column(
                                modifier = Modifier.padding(start = 38.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "• On-demand Colab T4 GPU: T4 only starts when you tap Watch Now, Download (translated subs), Generate Subtitles, or Get Lyrics from Whisper AI — direct Video/Audio downloads stay 100% on your phone.",
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                                Text(
                                    text = "• Share any video from Dailymotion, Bilibili, Vimeo, Twitch, TikTok, browsers, or YouTube -> SUBCOLAB and pick Watch Now (live stream) or Download (full MP4).",
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                                Text(
                                    text = "• Inside the player, swipe up/down on the left for brightness, right for volume, or double-tap ±10s.",
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                                Text(
                                    text = "• Leave the T4 GPU warm between videos for faster ~15s subtitle start.",
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Non-interrupting Ready-to-Watch Queued Offers ("Watch Now" / "Cancel Job")
        jobState.readyQueuedOffers.forEach { offer ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                border = BorderStroke(1.5.dp, SubcolabColors.SagePrimary.copy(alpha = 0.85f)),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = SubcolabColors.SuccessGreen,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (offer.isLiveStreaming) "Queued Video Ready to Watch" else "Queued Video Ready",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = SubcolabColors.SuccessGreen,
                            )
                            Text(
                                text = "${offer.titleSlug.replace('_', ' ')} • ${offer.cueCount} cues",
                                fontSize = 12.sp,
                                color = SubcolabColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onCancelQueuedOffer(offer.queueId) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "Cancel Job",
                                color = SubcolabColors.DangerRed,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                        }
                        Button(
                            onClick = { onSwitchToQueuedOffer(offer.queueId) },
                            modifier = Modifier.weight(1.3f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.SagePrimary,
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Watch Now", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // Active / Latest Job Progress Card (placed FIRST above Paste Video Link so shared/live jobs are immediately visible)
        if (jobState.phase != JobPhase.IDLE && (isRunning || !isBannerDismissed)) {
            val jobStatusCardContent: @Composable () -> Unit = {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                    border = BorderStroke(
                        1.dp,
                        when (jobState.phase) {
                            JobPhase.ERROR -> SubcolabColors.DangerRed.copy(alpha = 0.6f)
                            JobPhase.COMPLETED -> SubcolabColors.SuccessGreen.copy(alpha = 0.6f)
                            else -> SubcolabColors.GpuCyan.copy(alpha = 0.5f)
                        },
                    ),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when {
                                isRunning -> CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = SubcolabColors.GpuCyan,
                                    strokeWidth = 2.5.dp,
                                )
                                jobState.phase == JobPhase.COMPLETED -> Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = SubcolabColors.SuccessGreen,
                                )
                                jobState.phase == JobPhase.ERROR -> Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = SubcolabColors.DangerRed,
                                )
                                else -> Icon(
                                    Icons.Default.Memory,
                                    contentDescription = null,
                                    tint = SubcolabColors.SubtitleYellow,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = jobState.statusMessage,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = SubcolabColors.TextPrimary,
                                )
                                val origPart = if (jobState.origCueCount > 0) {
                                    " + ${jobState.origCueCount} ${jobState.detectedOrigLang?.uppercase() ?: "orig"}"
                                } else ""
                                Text(
                                    text = "${jobState.titleSlug.replace('_', ' ')} • ${jobState.cueCount} EN$origPart cues",
                                    fontSize = 12.sp,
                                    color = SubcolabColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!isRunning) {
                                IconButton(
                                    onClick = dismissCurrentJobBanner,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss banner",
                                        tint = SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        val hasTransferProgress = jobState.downloadPercent >= 0 ||
                            !jobState.downloadSpeedText.isNullOrBlank() ||
                            !jobState.downloadEtaText.isNullOrBlank() ||
                            jobState.playlistItemTotal > 0 ||
                            (jobState.mode == WorkflowMode.DOWNLOAD_AND_TRANSLATE && jobState.savePackStatus == SavePackStatus.SAVING)
                        if (isRunning && hasTransferProgress) {
                            val pct = when {
                                jobState.downloadPercent >= 0 -> jobState.downloadPercent.coerceIn(0, 100)
                                else -> jobState.saveProgressPercent.coerceIn(0, 100)
                            }
                            val itemBadge = if (jobState.playlistItemTotal > 0 && jobState.playlistItemIndex > 0) {
                                "Item ${jobState.playlistItemIndex} of ${jobState.playlistItemTotal} • "
                            } else ""
                            val telemetrySuffix = listOfNotNull(
                                jobState.downloadSpeedText?.takeIf { it.isNotBlank() },
                                jobState.downloadEtaText?.takeIf { it.isNotBlank() }?.let { "ETA $it" },
                            ).joinToString(" • ")
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = itemBadge + (jobState.saveStatusText ?: "Downloading media"),
                                        fontSize = 11.sp,
                                        color = SubcolabColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = buildString {
                                            append("$pct%")
                                            if (telemetrySuffix.isNotEmpty()) append(" • $telemetrySuffix")
                                        },
                                        fontSize = 11.sp,
                                        color = SubcolabColors.SubtitleYellow,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { pct / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = SubcolabColors.SubtitleYellow,
                                    trackColor = SubcolabColors.SurfaceElevated,
                                )
                            }
                        }

                        if (!jobState.translationProgressText.isNullOrBlank() && isRunning) {
                            Text(
                                text = "Subtitles: ${jobState.translationProgressText}",
                                fontSize = 11.sp,
                                color = SubcolabColors.GpuCyan,
                            )
                            if (!jobState.chunkDownloadStatus.isNullOrBlank()) {
                                Text(
                                    text = "Stream: ${jobState.chunkDownloadStatus}",
                                    fontSize = 11.sp,
                                    color = SubcolabColors.SubtitleYellow,
                                )
                            }
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp)),
                                color = SubcolabColors.GpuCyan,
                                trackColor = SubcolabColors.SurfaceElevated,
                            )
                        }

                        if (!jobState.errorMessage.isNullOrBlank()) {
                            Text(
                                text = jobState.errorMessage,
                                color = SubcolabColors.DangerRed,
                                fontSize = 12.sp,
                            )
                            val showColabSignInCta = !isRunning && !authState.isSignedIn && (
                                jobState.requiresColabAuth ||
                                    jobState.errorMessage.contains("Sign in to Google Colab", ignoreCase = true) ||
                                    jobState.errorMessage.contains("Colab session expired", ignoreCase = true)
                                )
                            if (showColabSignInCta) {
                                Button(
                                    onClick = onOpenColabAuthSettings,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SubcolabColors.SubtitleYellow,
                                        contentColor = SubcolabColors.Obsidian,
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "Sign in to Google Colab",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (jobState.isPlayerReady &&
                                (jobState.playableVideoSource != null || jobState.playableChunks.isNotEmpty()) &&
                                jobState.cueCount > 0
                            ) {
                                val isStreamingLive = jobState.playableChunks.isNotEmpty() && jobState.playableVideoSource == null
                                Button(
                                    onClick = onOpenPlayer,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SubcolabColors.SubtitleYellow,
                                        contentColor = SubcolabColors.Obsidian,
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isStreamingLive) "Watch Live" else "Watch Now",
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (!isRunning && (jobState.mode == WorkflowMode.DIRECT_AUDIO_ONLY || completedVideoCount > 0)) {
                                OutlinedButton(
                                    onClick = onJumpToDownloads,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.6f)),
                                ) {
                                    Text(
                                        text = if (jobState.mode == WorkflowMode.DIRECT_AUDIO_ONLY) "Open Audio" else "Videos ($completedVideoCount)",
                                        color = SubcolabColors.GpuCyan,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (isRunning) {
                                OutlinedButton(
                                    onClick = onCancelJob,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                                ) {
                                    Text(
                                        text = "Cancel",
                                        color = SubcolabColors.TextPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (jobState.queuedJobs.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = onSkipCurrentJob,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.7f)),
                                    ) {
                                        Text(
                                            text = "Skip",
                                            color = SubcolabColors.SubtitleYellow,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onCancelAllJobs,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.7f)),
                                    ) {
                                        Text(
                                            text = "All",
                                            color = SubcolabColors.DangerRed,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            if (jobState.phase == JobPhase.ERROR) {
                                OutlinedButton(
                                    onClick = onOpenDebugLogs,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.6f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BugReport,
                                        contentDescription = null,
                                        tint = SubcolabColors.DangerRed,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Debug Logs",
                                        color = SubcolabColors.DangerRed,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isRunning) {
                jobStatusCardContent()
            } else {
                SwipeDismissibleBanner(onDismiss = dismissCurrentJobBanner) {
                    jobStatusCardContent()
                }
            }
        }

        // Queued Job Process Boxes ("Queued No. 1", "Queued No. 2", ...) + Cancel All button
        if (jobState.queuedJobs.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Queue (${jobState.queuedJobs.size} waiting)",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedButton(
                    onClick = onCancelAllJobs,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text(
                        text = "Cancel All",
                        color = SubcolabColors.DangerRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        visibleQueuedJobs.forEachIndexed { idx, item ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = if (item.mode == WorkflowMode.WATCH_NOW) SubcolabColors.SagePrimary.copy(alpha = 0.2f) else SubcolabColors.SkyContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "Queued No. ${idx + 1}",
                            color = if (item.mode == WorkflowMode.WATCH_NOW) SubcolabColors.SagePrimary else SubcolabColors.SkyTextStrong,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.titleSlug.replace('_', ' '),
                            color = SubcolabColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val modeLabel = when (item.mode) {
                            WorkflowMode.WATCH_NOW -> "Watch Now"
                            WorkflowMode.DOWNLOAD_AND_TRANSLATE -> "Download"
                            WorkflowMode.DIRECT_VIDEO_ONLY -> if (item.videoMaxHeight <= 0) "Best Video" else "Video ${item.videoMaxHeight}p"
                            WorkflowMode.DIRECT_AUDIO_ONLY -> "Audio Music"
                            WorkflowMode.LOCAL_VIDEO_SUBTITLES -> "Local Video"
                        }
                        val subMeta = if (item.mode.usesColab) {
                            "${item.sourceLang} • ${WhisperModels.normalize(item.subtitleOptions.modelId)}"
                        } else {
                            "Phone Network Only"
                        }
                        Text(
                            text = "$modeLabel • $subMeta",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { onRemoveQueuedJob(item.queueId) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove from queue",
                            tint = SubcolabColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        val remainingQueuedCount = (jobState.queuedJobs.size - visibleQueuedJobs.size).coerceAtLeast(0)
        if (remainingQueuedCount > 0) {
            val stepCount = minOf(QueuePaginationHelpers.PAGE_SIZE, remainingQueuedCount)
            OutlinedButton(
                onClick = { visibleQueuedCount += QueuePaginationHelpers.PAGE_SIZE },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.6f)),
            ) {
                Text(
                    text = "Show more (+$stepCount of $remainingQueuedCount remaining)",
                    color = SubcolabColors.GpuCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Card 1: Compact URL Input + Single-Row Language + 2 Progressive-Disclosure Mode Cards
        val (_, clipError) = clipDraft.resolve()
        val isCustomLangSelected = GENERAL_QUICK_LANG_CHIPS.none { it.code.equals(selectedLang, ignoreCase = true) }
        val normalizedInputUrl = UrlUnwrapper.extractAndUnwrap(urlInput).trim()
        val activeProbeSuccess = (formatProbeState as? FormatProbeUiState.Success)
            ?.takeIf { it.url == normalizedInputUrl }
        val probedVideoOptions = activeProbeSuccess?.formats?.videoFormatOptions?.takeIf { it.isNotEmpty() }
            ?: GENERAL_DEFAULT_VIDEO_OPTIONS

        LaunchedEffect(probedVideoOptions) {
            if (probedVideoOptions.none { it.tier.maxHeight == selectedDirectVideoHeight }) {
                selectedDirectVideoHeight = probedVideoOptions.firstOrNull()?.tier?.maxHeight ?: VideoFormatTier.BEST.maxHeight
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Compact single-line URL input (clean, no cluttered hint inside)
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = onUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = null,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.SubtitleYellow,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                        cursorColor = SubcolabColors.SubtitleYellow,
                    ),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (urlInput.isNotEmpty()) {
                                IconButton(
                                    onClick = { onUrlChange("") },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear URL",
                                        tint = SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = onPasteClipboard,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = "Paste URL",
                                    tint = SubcolabColors.GpuCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = onOpenBatchList,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "Batch download list",
                                    tint = SubcolabColors.SubtitleYellow,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                )

                // Single-Row Spoken Language selector (Auto, Chinese, Korean, Japanese)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Language",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SubcolabColors.TextPrimary,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isCustomLangSelected) {
                                Surface(
                                    color = SubcolabColors.GpuCyanDark,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = selectedLang,
                                        color = SubcolabColors.GpuCyan,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .clickable(onClick = onOpenAllLanguages)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = SubcolabColors.GpuCyan,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("All ~99", color = SubcolabColors.GpuCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        GENERAL_QUICK_LANG_CHIPS.forEach { chip ->
                            val isSelected = selectedLang.equals(chip.code, ignoreCase = true)
                            Surface(
                                onClick = { onSelectLang(chip.code) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) SubcolabColors.SubtitleYellowDark else SubcolabColors.SurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) SubcolabColors.SubtitleYellow else SubcolabColors.BorderSubtle.copy(alpha = 0.65f),
                                ),
                                modifier = Modifier
                                    .weight(chip.weight)
                                    .height(34.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 2.dp),
                                ) {
                                    Text(
                                        text = chip.label,
                                        color = if (isSelected) SubcolabColors.SubtitleYellow else SubcolabColors.TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }

                // Option 1: Download / Watch + Subtitles (Progressive Disclosure Card)
                val option1Expanded = selectedActionMode == GeneralActionMode.SUBTITLES
                Surface(
                    color = if (option1Expanded) SubcolabColors.SurfaceElevated else SubcolabColors.SurfaceElevated.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (option1Expanded) SubcolabColors.SubtitleYellow.copy(alpha = 0.85f) else SubcolabColors.BorderSubtle.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedActionMode = if (option1Expanded) null else GeneralActionMode.SUBTITLES
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = SubcolabColors.SubtitleYellow,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Download / Watch + Subtitles",
                                color = if (option1Expanded) SubcolabColors.SubtitleYellow else SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = if (option1Expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = SubcolabColors.TextSecondary,
                            )
                        }

                        AnimatedVisibility(visible = option1Expanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.45f))

                                // Processing Engine selector
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        text = "AI Engine",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SubcolabColors.TextPrimary,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        val engineChips = listOf(
                                            ProcessingEngine.AUTO_GEMINI_THEN_COLAB to "Auto",
                                            ProcessingEngine.GEMINI_ONLY to "Gemini Only",
                                            ProcessingEngine.COLAB_ONLY to "Colab Only",
                                        )
                                        engineChips.forEach { (engine, label) ->
                                            val sel = settings.processingEngine == engine
                                            Surface(
                                                onClick = { onSetProcessingEngine(engine) },
                                                shape = RoundedCornerShape(9.dp),
                                                color = if (sel) SubcolabColors.GpuCyanDark else SubcolabColors.SurfaceDark,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (sel) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(30.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                                    Text(
                                                        text = label,
                                                        color = if (sel) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Subtitle Quality Mode (Fast vs Quality)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    SubtitleQualityMode.entries.forEach { mode ->
                                        val sel = settings.subtitleQualityMode == mode
                                        Surface(
                                            onClick = { onSetSubtitleQualityMode(mode) },
                                            shape = RoundedCornerShape(9.dp),
                                            color = if (sel) SubcolabColors.SagePrimary.copy(alpha = 0.22f) else SubcolabColors.SurfaceDark,
                                            border = BorderStroke(
                                                1.dp,
                                                if (sel) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(30.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                                Text(
                                                    text = mode.label,
                                                    color = if (sel) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }

                                // Transcribe (ASR) Model picker
                                val normAsrId = AiModelCatalog.normalizeAsrModelId(
                                    settings.transcribeModelId.ifBlank { settings.modelId },
                                    customModels,
                                    includeWhisperJav = settings.whisperJavUnlocked,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Transcribe (ASR) Model",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SubcolabColors.TextPrimary,
                                    )
                                    AiModelCatalog.transcribeModels(
                                        customModels,
                                        includeWhisperJav = settings.whisperJavUnlocked,
                                        whisperJavVersion = settings.whisperJavVersion,
                                    ).chunked(2).forEach { rowModels ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            rowModels.forEach { recipe ->
                                                val sel = normAsrId.equals(recipe.id, ignoreCase = true)
                                                val shortName = recipe.displayName
                                                    .replace("Systran ", "")
                                                    .replace("Faster-Whisper ", "FW ")
                                                val chipLabel = if (recipe.version.isNotBlank()) {
                                                    "$shortName v${recipe.version.removePrefix("v")}"
                                                } else {
                                                    shortName
                                                }
                                                Surface(
                                                    onClick = { onSetTranscribeModel(recipe.id) },
                                                    shape = RoundedCornerShape(9.dp),
                                                    color = if (sel) SubcolabColors.SubtitleYellowDark else SubcolabColors.SurfaceDark,
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (sel) SubcolabColors.SubtitleYellow else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(32.dp),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                                        Text(
                                                            text = chipLabel,
                                                            color = if (sel) SubcolabColors.SubtitleYellow else SubcolabColors.TextPrimary,
                                                            fontSize = 10.sp,
                                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                            if (rowModels.size == 1) Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }

                                // Translate Model picker (if custom translators exist and ASR isn't direct Gemini audio)
                                if (AiModelCatalog.hasCustomTranslateModels(customModels) &&
                                    !AiModelCatalog.isGeminiAsr(normAsrId, customModels)
                                ) {
                                    val normTransId = AiModelCatalog.normalizeTranslateModelId(settings.translateModelId, customModels)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Translate Model",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SubcolabColors.TextPrimary,
                                        )
                                        AiModelCatalog.translateModels(customModels).chunked(2).forEach { rowModels ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                rowModels.forEach { recipe ->
                                                    val sel = normTransId.equals(recipe.id, ignoreCase = true)
                                                    Surface(
                                                        onClick = { onSetTranslateModel(recipe.id) },
                                                        shape = RoundedCornerShape(9.dp),
                                                        color = if (sel) SubcolabColors.GpuCyanDark else SubcolabColors.SurfaceDark,
                                                        border = BorderStroke(
                                                            1.dp,
                                                            if (sel) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                        ),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(32.dp),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                                            Text(
                                                                text = recipe.displayName.replace(" (GGUF Q4_K_M)", "").replace(" Distilled", ""),
                                                                color = if (sel) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                                                fontSize = 10.sp,
                                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                }
                                                if (rowModels.size == 1) Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }

                                val beamApplicable = AiModelCatalog.isWhisperBeamSearchApplicable(
                                    asrModelId = normAsrId,
                                    processingEngine = settings.processingEngine,
                                    customModels = customModels,
                                )
                                HomeAudioPreFiltersSection(
                                    cleanAudio = linkCleanAudio,
                                    onCleanAudioChange = { linkCleanAudio = it },
                                    vocalBoost = linkVocalBoost,
                                    onVocalBoostChange = { linkVocalBoost = it },
                                    highPrecisionBeam = linkHighPrecisionBeam,
                                    onHighPrecisionBeamChange = { linkHighPrecisionBeam = it },
                                    beamApplicable = beamApplicable,
                                )

                                ClipSectionSelector(
                                    draft = clipDraft,
                                    onDraftChange = onClipDraftChange,
                                    compact = true,
                                )

                                if (isRunning) {
                                    Text(
                                        text = "Job active — tapping Download or Watch Now adds this link to Queued No. ${jobState.queuedJobs.size + 1}.",
                                        fontSize = 11.sp,
                                        color = SubcolabColors.GpuCyan,
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onStartDownloadJob(linkCleanAudio, linkVocalBoost, linkHighPrecisionBeam)
                                        },
                                        enabled = urlInput.isNotBlank() && clipError == null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.8f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.Download,
                                            contentDescription = null,
                                            tint = SubcolabColors.SkyTextStrong,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Download",
                                            color = SubcolabColors.SkyTextStrong,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            onStartWatchNowJob(linkCleanAudio, linkVocalBoost, linkHighPrecisionBeam)
                                        },
                                        enabled = urlInput.isNotBlank() && clipError == null,
                                        modifier = Modifier
                                            .weight(1.05f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SubcolabColors.SagePrimary,
                                            contentColor = Color.White,
                                        ),
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Watch Now",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Option 2: Download Only -> Video / Audio (Progressive Disclosure Card)
                val option2Expanded = selectedActionMode == GeneralActionMode.DIRECT_MEDIA
                Surface(
                    color = if (option2Expanded) SubcolabColors.SurfaceElevated else SubcolabColors.SurfaceElevated.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (option2Expanded) SubcolabColors.GpuCyan.copy(alpha = 0.85f) else SubcolabColors.BorderSubtle.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedActionMode = if (option2Expanded) null else GeneralActionMode.DIRECT_MEDIA
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = SubcolabColors.GpuCyan,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Download Only → Video / Audio",
                                color = if (option2Expanded) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = if (option2Expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = SubcolabColors.TextSecondary,
                            )
                        }

                        AnimatedVisibility(visible = option2Expanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.45f))

                                ClipSectionSelector(
                                    draft = clipDraft,
                                    onDraftChange = onClipDraftChange,
                                    compact = true,
                                )

                                // Check Formats button + inline probe status
                                val isCheckingFormats = formatProbeState is FormatProbeUiState.Loading
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "Video Formats (+ Audio)",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SubcolabColors.TextPrimary,
                                    )
                                    OutlinedButton(
                                        onClick = onProbeFormats,
                                        enabled = !isCheckingFormats,
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp),
                                    ) {
                                        if (isCheckingFormats) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(13.dp),
                                                color = SubcolabColors.GpuCyan,
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Checking...", color = SubcolabColors.GpuCyan, fontSize = 11.sp)
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = null,
                                                tint = SubcolabColors.GpuCyan,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = if (activeProbeSuccess != null) "Recheck Formats" else "Check Formats",
                                                color = SubcolabColors.GpuCyan,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }

                                if (formatProbeState is FormatProbeUiState.Error) {
                                    Text(
                                        text = formatProbeState.message,
                                        color = SubcolabColors.DangerRed,
                                        fontSize = 11.sp,
                                    )
                                }

                                // Video Format Tiers (Best Video / 1080p / 720p / 360p filtered strictly if probed)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        probedVideoOptions.forEach { option ->
                                            val sel = selectedDirectVideoHeight == option.tier.maxHeight
                                            Surface(
                                                onClick = { selectedDirectVideoHeight = option.tier.maxHeight },
                                                shape = RoundedCornerShape(9.dp),
                                                color = if (sel) SubcolabColors.GpuCyanDark else SubcolabColors.SurfaceDark,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (sel) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(34.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 3.dp)) {
                                                    Text(
                                                        text = option.tier.label,
                                                        color = if (sel) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    probedVideoOptions
                                        .firstOrNull { it.tier.maxHeight == selectedDirectVideoHeight }
                                        ?.hintText
                                        ?.let { hint ->
                                            Text(
                                                text = "Detected stream: $hint (with audio)",
                                                color = SubcolabColors.GpuCyan,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                }

                                // Audio-Only Quality Options (Best Audio / Best Opus / Best MP3)
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        text = "Audio-Only Quality",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SubcolabColors.TextPrimary,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        GENERAL_AUDIO_QUALITY_CHIPS.forEach { chip ->
                                            val sel = selectedDirectAudioPref == chip.pref
                                            Surface(
                                                onClick = { selectedDirectAudioPref = chip.pref },
                                                shape = RoundedCornerShape(9.dp),
                                                color = if (sel) SubcolabColors.SagePrimary.copy(alpha = 0.22f) else SubcolabColors.SurfaceDark,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (sel) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(32.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 3.dp)) {
                                                    Text(
                                                        text = chip.label,
                                                        color = if (sel) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    activeProbeSuccess?.formats?.audioFormats?.firstOrNull()?.let { topAudio ->
                                        Text(
                                            text = "Top audio stream: ${topAudio.label}",
                                            color = SubcolabColors.TextSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                if (isRunning) {
                                    Text(
                                        text = "Job active — tapping Download Video or Download Audio adds this link to Queued No. ${jobState.queuedJobs.size + 1}.",
                                        fontSize = 11.sp,
                                        color = SubcolabColors.GpuCyan,
                                    )
                                }

                                // Compact 1-tap destination chips (remembered per type; no blocking dialog)
                                val selectedVideoDest = DownloadDestinationRouter.resolveVideoDestination(libraryPrefs.lastVideoDownloadDest)
                                val selectedVideoFolderId = DownloadDestinationRouter.resolveValidFolderId(
                                    destination = selectedVideoDest,
                                    folderId = libraryPrefs.lastVideoDownloadFolderId,
                                    videoFolders = videoFolders,
                                    podcastFolders = podcastFolders,
                                )
                                val selectedAudioDest = DownloadDestinationRouter.resolveAudioDestination(libraryPrefs.lastAudioDownloadDest)
                                val selectedAudioFolderId = DownloadDestinationRouter.resolveValidFolderId(
                                    destination = selectedAudioDest,
                                    folderId = libraryPrefs.lastAudioDownloadFolderId,
                                    videoFolders = videoFolders,
                                    podcastFolders = podcastFolders,
                                )
                                val videoFolderPool = if (selectedVideoDest == MediaDownloadDestination.PODCASTS) podcastFolders else videoFolders
                                val audioFolderPool = if (selectedAudioDest == MediaDownloadDestination.PODCASTS) podcastFolders else emptyList()
                                var showVideoFolderMenu by remember { mutableStateOf(false) }
                                var showAudioFolderMenu by remember { mutableStateOf(false) }

                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Video →", color = SubcolabColors.TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                                        DownloadDestinationRouter.validDestinationsForVideo().forEach { dest ->
                                            val isSelected = selectedVideoDest == dest
                                            Surface(
                                                onClick = { onSetVideoDownloadDestination(dest, null) },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isSelected) SubcolabColors.GpuCyanDark else SubcolabColors.SurfaceElevated,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isSelected) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.55f),
                                                ),
                                                modifier = Modifier.height(24.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                    Text(
                                                        text = dest.label,
                                                        color = if (isSelected) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        if (videoFolderPool.isNotEmpty()) {
                                            Box {
                                                val folderName = selectedVideoFolderId?.let { id ->
                                                    videoFolderPool.firstOrNull { it.id == id }?.name
                                                } ?: "Root"
                                                Surface(
                                                    onClick = { showVideoFolderMenu = true },
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = SubcolabColors.SurfaceElevated,
                                                    border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
                                                    modifier = Modifier.height(24.dp),
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.padding(horizontal = 6.dp),
                                                    ) {
                                                        Icon(Icons.Default.Folder, contentDescription = null, tint = SubcolabColors.TextSecondary, modifier = Modifier.size(12.dp))
                                                        Spacer(modifier = Modifier.width(3.dp))
                                                        Text(folderName, color = SubcolabColors.TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                                DropdownMenu(
                                                    expanded = showVideoFolderMenu,
                                                    onDismissRequest = { showVideoFolderMenu = false },
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text("Root") },
                                                        onClick = {
                                                            showVideoFolderMenu = false
                                                            onSetVideoDownloadDestination(selectedVideoDest, null)
                                                        },
                                                    )
                                                    videoFolderPool.sortedBy { MediaFolderTree.breadcrumbLabel(videoFolderPool, it.id).lowercase() }.forEach { f ->
                                                        DropdownMenuItem(
                                                            text = { Text(MediaFolderTree.breadcrumbLabel(videoFolderPool, f.id)) },
                                                            onClick = {
                                                                showVideoFolderMenu = false
                                                                onSetVideoDownloadDestination(selectedVideoDest, f.id)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Audio →", color = SubcolabColors.TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                                        DownloadDestinationRouter.validDestinationsForAudio().forEach { dest ->
                                            val isSelected = selectedAudioDest == dest
                                            Surface(
                                                onClick = { onSetAudioDownloadDestination(dest, null) },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isSelected) SubcolabColors.SagePrimary.copy(alpha = 0.22f) else SubcolabColors.SurfaceElevated,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isSelected) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle.copy(alpha = 0.55f),
                                                ),
                                                modifier = Modifier.height(24.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                    Text(
                                                        text = dest.label,
                                                        color = if (isSelected) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        if (audioFolderPool.isNotEmpty()) {
                                            Box {
                                                val folderName = selectedAudioFolderId?.let { id ->
                                                    audioFolderPool.firstOrNull { it.id == id }?.name
                                                } ?: "Root"
                                                Surface(
                                                    onClick = { showAudioFolderMenu = true },
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = SubcolabColors.SurfaceElevated,
                                                    border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
                                                    modifier = Modifier.height(24.dp),
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.padding(horizontal = 6.dp),
                                                    ) {
                                                        Icon(Icons.Default.Folder, contentDescription = null, tint = SubcolabColors.TextSecondary, modifier = Modifier.size(12.dp))
                                                        Spacer(modifier = Modifier.width(3.dp))
                                                        Text(folderName, color = SubcolabColors.TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                                DropdownMenu(
                                                    expanded = showAudioFolderMenu,
                                                    onDismissRequest = { showAudioFolderMenu = false },
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text("Root") },
                                                        onClick = {
                                                            showAudioFolderMenu = false
                                                            onSetAudioDownloadDestination(selectedAudioDest, null)
                                                        },
                                                    )
                                                    audioFolderPool.sortedBy { MediaFolderTree.breadcrumbLabel(audioFolderPool, it.id).lowercase() }.forEach { f ->
                                                        DropdownMenuItem(
                                                            text = { Text(MediaFolderTree.breadcrumbLabel(audioFolderPool, f.id)) },
                                                            onClick = {
                                                                showAudioFolderMenu = false
                                                                onSetAudioDownloadDestination(selectedAudioDest, f.id)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onStartDirectVideoJobTo(
                                                selectedDirectVideoHeight,
                                                selectedVideoDest,
                                                selectedVideoFolderId,
                                            )
                                        },
                                        enabled = urlInput.isNotBlank() && clipError == null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.75f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Videocam,
                                            contentDescription = null,
                                            tint = SubcolabColors.GpuCyan,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Download Video",
                                            color = SubcolabColors.GpuCyan,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            onStartDirectAudioJobTo(
                                                selectedDirectAudioPref,
                                                selectedAudioDest,
                                                selectedAudioFolderId,
                                            )
                                        },
                                        enabled = urlInput.isNotBlank() && clipError == null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SubcolabColors.SagePrimary,
                                            contentColor = Color.White,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Download Audio",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Card 2: Saved Media on Device / Drive (Videos -> Subtitles, Audio -> Audio Tab)
        Card(
            colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "2. Saved Media on Device / Drive",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Pick a saved video to open it directly in the Videos tab (Play, Subtitles, Extract Audio, Rename, Hide), or pick an audio file to add & play it in the Audio tab.",
                    fontSize = 12.sp,
                    color = SubcolabColors.TextSecondary,
                )

                if (!selectedLocalVideoName.isNullOrBlank()) {
                    Surface(
                        color = SubcolabColors.SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.VideoFile, contentDescription = null, tint = SubcolabColors.GpuCyan)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = selectedLocalVideoName,
                                color = SubcolabColors.TextPrimary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onClearLocalVideo, enabled = !isRunning) {
                                Text("Clear", color = SubcolabColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (selectedLocalVideoUri == null) {
                    OutlinedButton(
                        onClick = onPickLocalVideo,
                        enabled = !isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = SubcolabColors.GpuCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Choose Media from Device / Drive",
                            color = SubcolabColors.GpuCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onPickLocalVideo,
                            enabled = !isRunning,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = SubcolabColors.GpuCyan,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Change",
                                color = SubcolabColors.GpuCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                        }

                        Button(
                            onClick = {
                                onStartLocalVideoJob(
                                    settings.cleanAudio,
                                    settings.defaultVocalBoost,
                                    settings.defaultHighPrecisionBeam,
                                )
                            },
                            enabled = !isRunning,
                            modifier = Modifier
                                .weight(1.25f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.SagePrimary,
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(Icons.Default.ClosedCaption, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Generate Subtitles",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        // Warm T4 GPU Session Card
        if (jobState.isGpuWarm) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Warm T4 Session",
                            style = MaterialTheme.typography.titleMedium,
                            color = SubcolabColors.GpuCyan,
                        )
                        Text(
                            text = "Whisper ${settings.modelId} weights stay cached in Colab VRAM for instant next jobs.",
                            fontSize = 12.sp,
                            color = SubcolabColors.TextSecondary,
                        )
                    }

                    OutlinedButton(
                        onClick = onPrepareNewLink,
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
                    ) {
                        Icon(
                            Icons.Default.AddLink,
                            contentDescription = null,
                            tint = SubcolabColors.GpuCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "New Video",
                            color = SubcolabColors.GpuCyan,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    OutlinedButton(
                        onClick = onStopT4Gpu,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            Icons.Default.StopCircle,
                            contentDescription = null,
                            tint = SubcolabColors.DangerRed,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Stop T4 GPU Runtime",
                            color = SubcolabColors.DangerRed,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun CanceledErrorTabContent(
    packs: List<SavedPack>,
    onClearAll: () -> Unit,
    onResumeFailedPack: (packId: String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Canceled / Error (${packs.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Resumable partial downloads keep their .part data until resumed or cleared.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 11.sp,
                )
            }
            OutlinedButton(
                onClick = onClearAll,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.65f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteForever,
                    contentDescription = null,
                    tint = SubcolabColors.DangerRed,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Clear All",
                    color = SubcolabColors.DangerRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(packs, key = { it.effectiveId }) { pack ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                    border = BorderStroke(
                        1.dp,
                        if (pack.isError) SubcolabColors.DangerRed.copy(alpha = 0.55f)
                        else SubcolabColors.SubtitleYellow.copy(alpha = 0.45f),
                    ),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = pack.displayName,
                                color = SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val pctSuffix = if (pack.hasResumableFailedDownload && pack.failedProgressPercent in 0..99) {
                                " • ${pack.failedProgressPercent}% saved"
                            } else ""
                            val badgeText = when {
                                pack.isError && !pack.errorSummary.isNullOrBlank() -> "Error$pctSuffix: ${pack.errorSummary}"
                                pack.isError -> "Error$pctSuffix"
                                else -> "Canceled$pctSuffix"
                            }
                            Surface(
                                color = if (pack.isError) {
                                    SubcolabColors.DangerRed.copy(alpha = 0.16f)
                                } else {
                                    SubcolabColors.SubtitleYellowDark
                                },
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = badgeText,
                                    color = if (pack.isError) SubcolabColors.DangerRed else SubcolabColors.SubtitleYellow,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (pack.hasResumableFailedDownload) {
                                Button(
                                    onClick = { onResumeFailedPack(pack.effectiveId) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SubcolabColors.SagePrimary,
                                        contentColor = SubcolabColors.TextPrimary,
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    val resumeLabel = if (pack.failedProgressPercent in 0..99) {
                                        "Resume (${pack.failedProgressPercent}%)"
                                    } else {
                                        "Resume"
                                    }
                                    Text(resumeLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (pack.sourceUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(pack.sourceUrl))
                                        android.widget.Toast.makeText(context, "Link copied", android.widget.Toast.LENGTH_SHORT).show()
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.65f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        tint = SubcolabColors.GpuCyan,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Copy Link", color = SubcolabColors.GpuCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideosTabContent(
    savedPacks: List<SavedPack>,
    videoFolders: List<PodcastFolder> = emptyList(),
    activePackId: String?,
    highlightedPackId: String? = null,
    isVaultUnlocked: Boolean = false,
    isRunning: Boolean,
    isSingleJobRunning: Boolean = isRunning,
    isColabBusy: Boolean = isRunning,
    activeLocalDownloadPackId: String? = null,
    jobStatusText: String,
    batchSubtitleState: BatchSubtitleState = BatchSubtitleState(),
    isSelectMode: Boolean = false,
    selectedPackIds: Set<String> = emptySet(),
    onEnterSelectMode: (initialPackId: String?) -> Unit = {},
    onExitSelectMode: () -> Unit = {},
    onToggleSelectPack: (String) -> Unit = {},
    onSelectAllPacks: () -> Unit = {},
    onClearPackSelection: () -> Unit = {},
    onOpenBatchSubtitleOptions: () -> Unit = {},
    onSkipCurrentBatchItem: () -> Unit = {},
    onCancelBatch: () -> Unit = {},
    onRetryFailedBatch: () -> Unit = {},
    onDismissBatchBanner: () -> Unit = {},
    isColabSignedIn: Boolean = true,
    onOpenColabAuthSettings: () -> Unit = {},
    onEnsurePackThumbnail: (packId: String) -> Unit,
    onRenamePack: (SavedPack) -> Unit,
    onClickVideo: (SavedPack) -> Unit,
    onClickSubtitles: (SavedPack) -> Unit,
    onPlayPack: (SavedPack) -> Unit,
    onExtractAudioPack: (SavedPack) -> Unit,
    onHidePack: (SavedPack) -> Unit,
    onUnhidePack: (SavedPack) -> Unit,
    onLockVault: () -> Unit,
    onDeletePack: (SavedPack) -> Unit,
    onCancelJob: () -> Unit,
    podcastKeys: Set<String> = emptySet(),
    onTogglePodcastPack: (SavedPack, Boolean) -> Unit = { _, _ -> },
    onOpenInFfmpegEditor: (SavedPack) -> Unit = {},
    onOpenMultipleInFfmpegEditor: (List<SavedPack>) -> Unit = {},
    onCreateVideoFolder: (name: String, initialPackIds: List<String>, parentFolderId: String?) -> PodcastFolder? = { _, _, _ -> null },
    onRenameVideoFolder: (folderId: String, newName: String) -> Boolean = { _, _ -> false },
    onMoveVideoFolder: (folderId: String, targetParentId: String?) -> Boolean = { _, _ -> false },
    onDeleteVideoFolder: (folderId: String) -> Unit = {},
    onAddItemsToVideoFolder: (folderId: String, packIds: List<String>) -> Unit = { _, _ -> },
    onRemoveItemFromVideoFolder: (folderId: String, packId: String) -> Unit = { _, _ -> },
    onSetItemVideoFolders: (packId: String, folderIds: Set<String>) -> Unit = { _, _ -> },
    podcastFolders: List<PodcastFolder> = emptyList(),
    initialActiveFolderId: String? = null,
    onActiveFolderChanged: (String?) -> Unit = {},
    videosListState: LazyListState = rememberLazyListState(),
    onMoveVideoPackToDestination: (String, MoveDestinationTab, String?) -> Unit = { _, _, _ -> },
    onCreatePodcastFolder: (name: String, initialItemKeys: List<String>, parentFolderId: String?) -> PodcastFolder? = { _, _, _ -> null },
    onImportVideoUris: (List<Uri>, targetFolderId: String?) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var activeFolderId by remember { mutableStateOf<String?>(initialActiveFolderId) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var renameFolderTarget by remember { mutableStateOf<PodcastFolder?>(null) }
    var moveFolderTarget by remember { mutableStateOf<PodcastFolder?>(null) }
    var deleteFolderTarget by remember { mutableStateOf<PodcastFolder?>(null) }
    var movePacksTargets by remember { mutableStateOf<List<SavedPack>>(emptyList()) }

    val activeFolder = remember(videoFolders, activeFolderId) {
        activeFolderId?.let { id -> videoFolders.firstOrNull { it.id == id } }
    }
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            onImportVideoUris(uris, activeFolder?.id)
        }
    }
    LaunchedEffect(activeFolderId, videoFolders) {
        if (activeFolderId != null && activeFolder == null) {
            activeFolderId = null
        }
    }
    LaunchedEffect(activeFolder?.id) {
        onActiveFolderChanged(activeFolder?.id)
    }
    BackHandler(enabled = activeFolder != null && !isSelectMode) {
        activeFolderId = activeFolder?.parentFolderId
    }

    val packsById = remember(savedPacks) { savedPacks.associateBy { it.effectiveId } }
    val rawChildFolders = remember(videoFolders, activeFolder?.id) {
        MediaFolderTree.childrenOf(videoFolders, activeFolder?.id)
    }
    val childFolders = remember(videoFolders, rawChildFolders, packsById, searchQuery) {
        VideoSearchHelper.filterChildFolders(videoFolders, rawChildFolders, packsById, searchQuery)
    }
    val displayedPacks = remember(savedPacks, videoFolders, activeFolder, searchQuery) {
        CanonicalMediaIdentity.deduplicatePacks(
            VideoSearchHelper.filterPacksInScope(savedPacks, videoFolders, activeFolder, searchQuery),
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search videos, folder, or channel...", fontSize = 12.sp, maxLines = 1) },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = SubcolabColors.TextSecondary,
                    )
                },
                trailingIcon = {
                    IconButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = if (searchQuery.isNotEmpty()) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.55f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubcolabColors.AccentVideos,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            Box {
                Surface(
                    onClick = { showAddMenu = true },
                    shape = RoundedCornerShape(10.dp),
                    color = SubcolabColors.AccentVideos.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, SubcolabColors.AccentVideos.copy(alpha = 0.42f)),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add video or folder",
                            tint = SubcolabColors.AccentVideos,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showAddMenu,
                    onDismissRequest = { showAddMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Add Video") },
                        leadingIcon = { Icon(Icons.Default.VideoLibrary, contentDescription = null, tint = SubcolabColors.AccentVideos, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showAddMenu = false
                            videoPickerLauncher.launch(arrayOf("video/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("New Folder") },
                        leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = SubcolabColors.AccentVideos, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showAddMenu = false
                            showNewFolderDialog = true
                        },
                    )
                }
            }
        }

        if (savedPacks.isEmpty() && videoFolders.isEmpty()) {
            if (batchSubtitleState.hasVisibleBanner) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    BatchSubtitleBanner(
                        state = batchSubtitleState,
                        isAnyOtherRunning = isSingleJobRunning,
                        isColabSignedIn = isColabSignedIn,
                        onOpenColabAuth = onOpenColabAuthSettings,
                        onSkipCurrent = onSkipCurrentBatchItem,
                        onCancelBatch = onCancelBatch,
                        onRetryFailed = onRetryFailedBatch,
                        onDismiss = onDismissBatchBanner,
                    )
                }
            }
            if (isVaultUnlocked) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = onLockVault,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = SubcolabColors.SubtitleYellow, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Lock Vault", color = SubcolabColors.SubtitleYellow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        color = SubcolabColors.SurfaceElevated,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.size(72.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.VideoLibrary,
                                contentDescription = null,
                                tint = SubcolabColors.GpuCyan,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                    }
                    Text(
                        text = "No Videos Yet",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "Tap + above to add device videos or create a folder. Downloaded videos and translated subtitle packs also appear here.",
                        fontSize = 13.sp,
                        color = SubcolabColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else LazyColumn(
            state = videosListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (batchSubtitleState.hasVisibleBanner) {
                item(key = "batch_subtitle_banner") {
                    BatchSubtitleBanner(
                        state = batchSubtitleState,
                        isAnyOtherRunning = isSingleJobRunning,
                        isColabSignedIn = isColabSignedIn,
                        onOpenColabAuth = onOpenColabAuthSettings,
                        onSkipCurrent = onSkipCurrentBatchItem,
                        onCancelBatch = onCancelBatch,
                        onRetryFailed = onRetryFailedBatch,
                        onDismiss = onDismissBatchBanner,
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when {
                            isSelectMode -> "${selectedPackIds.size} of ${savedPacks.size} selected"
                            isVaultUnlocked -> "Saved Videos + Hidden Vault (Unlocked)"
                            activeFolder != null -> "${activeFolder.name} (${displayedPacks.size})"
                            else -> "Saved Videos (Downloads/SUBCOLAB)"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            isSelectMode -> SubcolabColors.GpuCyan
                            isVaultUnlocked -> SubcolabColors.SubtitleYellow
                            else -> SubcolabColors.TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSelectMode) {
                            val allSelected = selectedPackIds.size >= savedPacks.size
                            TextButton(
                                onClick = {
                                    if (allSelected) onClearPackSelection() else onSelectAllPacks()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp),
                            ) {
                                Text(
                                    text = if (allSelected) "Clear" else "Select All",
                                    color = SubcolabColors.GpuCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            OutlinedButton(
                                onClick = onExitSelectMode,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(30.dp),
                            ) {
                                Text(
                                    text = "Cancel",
                                    color = SubcolabColors.TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onEnterSelectMode(null) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.55f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SelectAll,
                                    contentDescription = null,
                                    tint = SubcolabColors.GpuCyan,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Select",
                                    color = SubcolabColors.GpuCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (isVaultUnlocked) {
                                OutlinedButton(
                                    onClick = onLockVault,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = SubcolabColors.SubtitleYellow,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Lock Vault",
                                        color = SubcolabColors.SubtitleYellow,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (activeFolder != null) {
                item(key = "vfolder_breadcrumb_${activeFolder.id}") {
                    val pathLabel = remember(videoFolders, activeFolder.id) {
                        MediaFolderTree.breadcrumbLabel(videoFolders, activeFolder.id)
                    }
                    Surface(
                        color = SubcolabColors.SurfaceElevated.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(
                                onClick = { activeFolderId = activeFolder.parentFolderId },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = SubcolabColors.GpuCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = SubcolabColors.GpuCyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = pathLabel,
                                color = SubcolabColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (childFolders.isNotEmpty()) {
                items(childFolders, key = { "vfolder_${it.id}" }) { folder ->
                    var folderMenuExpanded by remember(folder.id) { mutableStateOf(false) }
                    val subCount = remember(videoFolders, folder.id) {
                        MediaFolderTree.childrenOf(videoFolders, folder.id).size
                    }
                    val totalItems = remember(videoFolders, folder.id) {
                        MediaFolderTree.totalItemCountIncludingDescendants(videoFolders, folder.id)
                    }
                    val coverPack = remember(folder.itemKeys, packsById) {
                        folder.itemKeys.firstNotNullOfOrNull { packsById[it] }
                    }
                    val coverBitmap = rememberCachedImageBitmap(coverPack?.thumbnailPath, maxSizePx = 160)

                    Surface(
                        onClick = { if (!isSelectMode) activeFolderId = folder.id },
                        color = SubcolabColors.SurfaceDark,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SubcolabColors.GpuCyanDark.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (coverBitmap != null) {
                                    Image(
                                        bitmap = coverBitmap,
                                        contentDescription = folder.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = SubcolabColors.GpuCyan,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.name,
                                    color = SubcolabColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subtitleParts = buildList {
                                    add("$totalItems video${if (totalItems == 1) "" else "s"}")
                                    if (subCount > 0) add("$subCount subfolder${if (subCount == 1) "" else "s"}")
                                }
                                Text(
                                    text = subtitleParts.joinToString(" • "),
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { folderMenuExpanded = true },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Folder options",
                                        tint = SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = folderMenuExpanded,
                                    onDismissRequest = { folderMenuExpanded = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Play First Video") },
                                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                                        enabled = coverPack != null,
                                        onClick = {
                                            folderMenuExpanded = false
                                            coverPack?.let { onPlayPack(it) }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                        onClick = {
                                            folderMenuExpanded = false
                                            renameFolderTarget = folder
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Move to…") },
                                        leadingIcon = { Icon(Icons.Default.DriveFileMove, contentDescription = null) },
                                        onClick = {
                                            folderMenuExpanded = false
                                            moveFolderTarget = folder
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete Folder", color = SubcolabColors.DangerRed) },
                                        leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = SubcolabColors.DangerRed) },
                                        onClick = {
                                            folderMenuExpanded = false
                                            deleteFolderTarget = folder
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (searchQuery.isNotBlank() && displayedPacks.isEmpty() && childFolders.isEmpty()) {
                item(key = "videos_search_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = SubcolabColors.TextSecondary.copy(alpha = 0.7f),
                            modifier = Modifier.size(30.dp),
                        )
                        Text(
                            text = "No videos match \"${searchQuery.trim()}\"",
                            color = SubcolabColors.TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Try a different title, folder name, or channel.",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else if (activeFolder != null && displayedPacks.isEmpty() && childFolders.isEmpty()) {
                item(key = "vfolder_empty_${activeFolder.id}") {
                    Text(
                        text = "This folder is empty. Use a video's 3-dot menu → Move to…, or tap + Folder.",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 20.dp, horizontal = 8.dp),
                    )
                }
            }

            items(displayedPacks, key = { it.effectiveId }) { pack ->
                val isSelected = pack.effectiveId in selectedPackIds
                val isTargetMidLocalDownload = activeLocalDownloadPackId == pack.effectiveId
                val isBatchActiveOnThisPack = batchSubtitleState.isRunning &&
                    (batchSubtitleState.currentGpuPackId == pack.effectiveId || batchSubtitleState.currentPrepPackId == pack.effectiveId)
                val isThisPackRunning = (isSingleJobRunning && activePackId == pack.effectiveId) || isBatchActiveOnThisPack
                val activeBatchItem = remember(batchSubtitleState.items, pack.effectiveId) {
                    batchSubtitleState.items.firstOrNull { it.packId == pack.effectiveId }
                }
                val activePackStatusText = when {
                    isSingleJobRunning && activePackId == pack.effectiveId -> jobStatusText
                    isBatchActiveOnThisPack -> activeBatchItem?.progressText
                        ?: if (batchSubtitleState.currentGpuPackId == pack.effectiveId) batchSubtitleState.currentGpuStatus else batchSubtitleState.currentPrepStatus
                    else -> null
                } ?: jobStatusText
                val isHighlighted = highlightedPackId == pack.effectiveId
                val hasVideo = pack.hasVideo
                val hasAudio = pack.hasAudioTrack
                val hasSubs = pack.hasSubtitles
                var menuExpanded by remember(pack.effectiveId) { mutableStateOf(false) }

                LaunchedEffect(pack.effectiveId, pack.thumbnailPath, pack.mp4UriString, pack.internalVideoPath, pack.vaultVideoPath) {
                    if (pack.thumbnailPath.isNullOrBlank()) {
                        onEnsurePackThumbnail(pack.effectiveId)
                    }
                }

                val thumbBitmap = rememberCachedImageBitmap(pack.thumbnailPath, maxSizePx = 280)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                if (isSelectMode) {
                                    onToggleSelectPack(pack.effectiveId)
                                }
                            },
                            onLongClick = {
                                if (!isSelectMode) {
                                    onEnterSelectMode(pack.effectiveId)
                                } else {
                                    onToggleSelectPack(pack.effectiveId)
                                }
                            },
                        ),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelectMode && isSelected) {
                            SubcolabColors.GpuCyanDark.copy(alpha = 0.35f)
                        } else {
                            SubcolabColors.SurfaceDark
                        },
                    ),
                    border = BorderStroke(
                        width = if (isSelected || isHighlighted || isThisPackRunning) 1.5.dp else 1.dp,
                        color = when {
                            isSelectMode && isSelected -> SubcolabColors.GpuCyan
                            isThisPackRunning -> SubcolabColors.GpuCyan.copy(alpha = 0.85f)
                            isHighlighted -> SubcolabColors.SubtitleYellow.copy(alpha = 0.85f)
                            pack.isHiddenInVault -> SubcolabColors.SubtitleYellow.copy(alpha = 0.45f)
                            else -> SubcolabColors.BorderSubtle
                        },
                    ),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Header: Video Thumbnail / Album Cover Art + Editable Title + Overflow Actions + Metadata
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (isSelectMode) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(width = 96.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SubcolabColors.SurfaceElevated),
                                contentAlignment = Alignment.Center,
                            ) {
                            if (thumbBitmap != null) {
                                Image(
                                    bitmap = thumbBitmap!!,
                                    contentDescription = pack.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    imageVector = when {
                                        hasAudio && !hasVideo -> Icons.Default.MusicNote
                                        hasVideo -> Icons.Default.Videocam
                                        else -> Icons.Default.VideoFile
                                    },
                                    contentDescription = null,
                                    tint = SubcolabColors.TextSecondary.copy(alpha = 0.65f),
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            if (pack.isHiddenInVault) {
                                Surface(
                                    color = SubcolabColors.SubtitleYellow.copy(alpha = 0.92f),
                                    shape = RoundedCornerShape(5.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = SubcolabColors.Obsidian,
                                            modifier = Modifier.size(9.dp),
                                        )
                                        Text(
                                            text = "Vault",
                                            color = SubcolabColors.Obsidian,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                            if (pack.isCancelled) {
                                Surface(
                                    color = SubcolabColors.DangerRed.copy(alpha = 0.88f),
                                    shape = RoundedCornerShape(5.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp),
                                ) {
                                    Text(
                                        text = "Canceled",
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                            } else if (hasAudio && !hasVideo) {
                                Surface(
                                    color = SubcolabColors.SagePrimary.copy(alpha = 0.9f),
                                    shape = RoundedCornerShape(5.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp),
                                ) {
                                    Text(
                                        text = (pack.audioExt ?: "AUDIO").uppercase(),
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = pack.displayName,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = SubcolabColors.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onRenamePack(pack) },
                                    enabled = !isSelectMode && !isThisPackRunning,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Rename file",
                                        tint = SubcolabColors.GpuCyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Box {
                                    IconButton(
                                        onClick = { menuExpanded = true },
                                        enabled = !isSelectMode,
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = "Video options",
                                            tint = SubcolabColors.TextSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Play in libmpv") },
                                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                                            enabled = hasVideo || hasAudio,
                                            onClick = {
                                                menuExpanded = false
                                                onPlayPack(pack)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(if (hasSubs) "Re-generate / Improve Subtitles" else "Generate / Translate Subtitles")
                                            },
                                            leadingIcon = { Icon(Icons.Default.ClosedCaption, contentDescription = null) },
                                            enabled = !isColabBusy && !isTargetMidLocalDownload,
                                            onClick = {
                                                menuExpanded = false
                                                onClickSubtitles(pack)
                                            },
                                        )
                                        if (!pack.isHiddenInVault) {
                                            DropdownMenuItem(
                                                text = { Text("Extract Audio") },
                                                leadingIcon = { Icon(Icons.Default.MusicNote, contentDescription = null) },
                                                enabled = !isRunning && hasVideo,
                                                onClick = {
                                                    menuExpanded = false
                                                    onExtractAudioPack(pack)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Move to…") },
                                                leadingIcon = { Icon(Icons.Default.DriveFileMove, contentDescription = null) },
                                                onClick = {
                                                    menuExpanded = false
                                                    movePacksTargets = listOf(pack)
                                                },
                                            )
                                            if (activeFolder != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Remove from Folder") },
                                                    leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        onRemoveItemFromVideoFolder(activeFolder.id, pack.effectiveId)
                                                    },
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("Open in FFmpeg Editor") },
                                                leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null) },
                                                enabled = !isThisPackRunning && hasVideo,
                                                onClick = {
                                                    menuExpanded = false
                                                    onOpenInFfmpegEditor(pack)
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("Rename") },
                                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                            enabled = !isThisPackRunning,
                                            onClick = {
                                                menuExpanded = false
                                                onRenamePack(pack)
                                            },
                                        )
                                        if (pack.isHiddenInVault) {
                                            if (isVaultUnlocked) {
                                                DropdownMenuItem(
                                                    text = { Text("Unhide (Restore)") },
                                                    leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null) },
                                                    enabled = !isThisPackRunning,
                                                    onClick = {
                                                        menuExpanded = false
                                                        onUnhidePack(pack)
                                                    },
                                                )
                                            }
                                        } else {
                                            DropdownMenuItem(
                                                text = { Text("Hide in Vault") },
                                                leadingIcon = { Icon(Icons.Default.VisibilityOff, contentDescription = null) },
                                                enabled = !isThisPackRunning && hasVideo,
                                                onClick = {
                                                    menuExpanded = false
                                                    onHidePack(pack)
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("Delete", color = SubcolabColors.DangerRed) },
                                            leadingIcon = {
                                                Icon(Icons.Default.DeleteForever, contentDescription = null, tint = SubcolabColors.DangerRed)
                                            },
                                            enabled = !isThisPackRunning,
                                            onClick = {
                                                menuExpanded = false
                                                onDeletePack(pack)
                                            },
                                        )
                                    }
                                }
                            }
                            val langSummary = buildList {
                                if (pack.isHiddenInVault) {
                                    add("Hidden Vault")
                                }
                                if (pack.isCancelled && !hasVideo && !hasAudio && !hasSubs) {
                                    add("Canceled • Tap Get Video / Audio / Subs")
                                } else {
                                    pack.artist?.takeIf { it.isNotBlank() }?.let { add(it) }
                                        ?: add(if (pack.isLocalVideo) "Device Video" else "Folder: ${pack.effectiveFolder}")
                                }
                                if (hasAudio) {
                                    add(pack.audioQualityLabel ?: (pack.audioExt ?: "Audio").uppercase())
                                }
                                if (pack.cueCount > 0) add("${pack.cueCount} EN")
                                if (pack.origCueCount > 0) {
                                    add("${pack.origCueCount} ${(pack.detectedLang ?: "ORIG").uppercase()}")
                                }
                                MediaDateFormatter.formatDurationMs(pack.durationMs)?.let { add(it) }
                                MediaDateFormatter.formatUploadOrAddedLabel(
                                    uploadDate = pack.uploadDate,
                                    fallbackYear = pack.uploadYear,
                                    addedAtMs = pack.createdAtMs,
                                )?.let { add(it) }
                            }.joinToString(" • ")
                            Text(
                                text = langSummary,
                                fontSize = 11.sp,
                                color = when {
                                    pack.isHiddenInVault -> SubcolabColors.SubtitleYellow
                                    pack.isCancelled && !hasVideo && !hasAudio && !hasSubs -> SubcolabColors.DangerRed.copy(alpha = 0.85f)
                                    else -> SubcolabColors.TextSecondary
                                },
                                maxLines = 2,
                                lineHeight = 14.5.sp,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isThisPackRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = SubcolabColors.GpuCyan,
                                strokeWidth = 2.5.dp,
                            )
                        }
                    }

                    if (isThisPackRunning) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = activePackStatusText,
                                fontSize = 11.sp,
                                color = SubcolabColors.GpuCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    if (isBatchActiveOnThisPack) {
                                        onSkipCurrentBatchItem()
                                    } else {
                                        onCancelJob()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = if (isBatchActiveOnThisPack) "Skip" else "Stop",
                                    color = SubcolabColors.DangerRed,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }

                    // Side-by-side Video & Subtitles Status/Action Buttons (Lit vs Dull)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Video Button
                        Surface(
                            onClick = { onClickVideo(pack) },
                            enabled = !isSelectMode && !isRunning && !(pack.isLocalVideo && hasVideo),
                            shape = RoundedCornerShape(12.dp),
                            color = if (hasVideo) {
                                SubcolabColors.GpuCyanDark.copy(alpha = 0.75f)
                            } else {
                                SubcolabColors.SurfaceElevated.copy(alpha = 0.55f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (hasVideo) SubcolabColors.GpuCyan.copy(alpha = 0.7f)
                                else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = if (hasVideo) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                    contentDescription = null,
                                    tint = if (hasVideo) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary.copy(alpha = 0.65f),
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        pack.isLocalVideo && hasVideo -> "Device Video"
                                        hasVideo -> "Video • ${pack.videoResolution}p"
                                        else -> "Get Video"
                                    },
                                    color = if (hasVideo) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary.copy(alpha = 0.75f),
                                    fontWeight = if (hasVideo) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // Subtitles Button — decoupled from background local/batch downloads
                        Surface(
                            onClick = { onClickSubtitles(pack) },
                            enabled = !isSelectMode && !isColabBusy && !isTargetMidLocalDownload,
                            shape = RoundedCornerShape(12.dp),
                            color = if (hasSubs) {
                                SubcolabColors.SubtitleYellowDark.copy(alpha = 0.85f)
                            } else {
                                SubcolabColors.SurfaceElevated.copy(alpha = 0.55f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (hasSubs) SubcolabColors.SubtitleYellow.copy(alpha = 0.75f)
                                else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ClosedCaption,
                                    contentDescription = null,
                                    tint = if (hasSubs) SubcolabColors.SubtitleYellow else SubcolabColors.TextSecondary.copy(alpha = 0.65f),
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        hasSubs && pack.origCueCount > 0 -> "Subs • EN+${(pack.detectedLang ?: "ORIG").uppercase()}"
                                        hasSubs -> "Subs • ${pack.cueCount} EN"
                                        else -> "Get Subtitles"
                                    },
                                    color = if (hasSubs) SubcolabColors.SubtitleYellow else SubcolabColors.TextSecondary.copy(alpha = 0.75f),
                                    fontWeight = if (hasSubs) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Bottom Row: Play in SUBCOLAB + Delete (external Player button & -F audio block removed)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onPlayPack(pack) },
                            enabled = !isSelectMode && (hasVideo || hasAudio),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(42.dp),
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.SagePrimary,
                                contentColor = Color.White,
                                disabledContainerColor = SubcolabColors.SurfaceElevated,
                                disabledContentColor = SubcolabColors.TextSecondary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Play",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            )
                        }

                        OutlinedButton(
                            onClick = { onDeletePack(pack) },
                            enabled = !isSelectMode && !isThisPackRunning,
                            modifier = Modifier
                                .weight(0.95f)
                                .height(42.dp),
                            shape = RoundedCornerShape(11.dp),
                            border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteForever,
                                contentDescription = "Delete Permanently",
                                tint = SubcolabColors.DangerRed,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete", color = SubcolabColors.DangerRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }

        if (isSelectMode && selectedPackIds.isNotEmpty()) {
            Surface(
                color = SubcolabColors.SurfaceDark,
                tonalElevation = 6.dp,
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${selectedPackIds.size} video${if (selectedPackIds.size == 1) "" else "s"} selected",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = SubcolabColors.TextPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = {
                                val orderedPacks = selectedPackIds.mapNotNull { id -> packsById[id] }
                                if (orderedPacks.isNotEmpty()) {
                                    movePacksTargets = orderedPacks
                                }
                            },
                            modifier = Modifier.weight(0.95f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DriveFileMove,
                                contentDescription = null,
                                tint = SubcolabColors.TextPrimary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Move to…",
                                color = SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val orderedPacks = selectedPackIds.mapNotNull { id -> packsById[id] }
                                    .filter { it.hasVideo }
                                if (orderedPacks.isEmpty()) {
                                    Toast.makeText(context, "Select videos with a video file for FFmpeg Editor.", Toast.LENGTH_SHORT).show()
                                } else {
                                    onOpenMultipleInFfmpegEditor(orderedPacks)
                                }
                            },
                            modifier = Modifier.weight(0.9f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCut,
                                contentDescription = null,
                                tint = SubcolabColors.GpuCyan,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "FFmpeg",
                                color = SubcolabColors.GpuCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = onOpenBatchSubtitleOptions,
                            enabled = !isColabBusy,
                            modifier = Modifier.weight(1.15f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.SubtitleYellow,
                                contentColor = SubcolabColors.Obsidian,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ClosedCaption,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Subtitles (${selectedPackIds.size})",
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text(if (activeFolder == null) "New Video Folder" else "New Subfolder", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            },
            confirmButton = {
                Button(
                    enabled = name.trim().isNotBlank(),
                    onClick = {
                        onCreateVideoFolder(name.trim(), emptyList(), activeFolder?.id)
                        showNewFolderDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.GpuCyan, contentColor = SubcolabColors.Obsidian),
                ) {
                    Text("Create")
                }
            },
        )
    }

    renameFolderTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameFolderTarget = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Rename Folder", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            dismissButton = {
                TextButton(onClick = { renameFolderTarget = null }) { Text("Cancel") }
            },
            confirmButton = {
                Button(
                    enabled = newName.trim().isNotBlank(),
                    onClick = {
                        onRenameVideoFolder(target.id, newName.trim())
                        renameFolderTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.GpuCyan, contentColor = SubcolabColors.Obsidian),
                ) {
                    Text("Rename")
                }
            },
        )
    }

    moveFolderTarget?.let { folder ->
        MoveToDialog(
            title = "Move to…",
            subtitle = folder.name,
            itemKind = MoveItemKind.VIDEO_FOLDER,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            initialTab = MoveDestinationTab.VIDEOS,
            initialFolderId = folder.parentFolderId,
            movingFolderId = folder.id,
            accentColor = SubcolabColors.GpuCyan,
            onDismiss = { moveFolderTarget = null },
            onCreateFolder = { tab, name, parentId ->
                if (tab == MoveDestinationTab.VIDEOS) onCreateVideoFolder(name, emptyList(), parentId) else null
            },
            onConfirm = { _, newParentId ->
                val ok = onMoveVideoFolder(folder.id, newParentId)
                moveFolderTarget = null
                if (!ok) {
                    Toast.makeText(context, "Cannot move a folder inside itself or its descendant.", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    deleteFolderTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Delete \"${target.name}\"?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Only the folder grouping is removed. Child folders and videos move up one level and no files on disk are deleted.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 12.5.sp,
                )
            },
            dismissButton = {
                TextButton(onClick = { deleteFolderTarget = null }) { Text("Cancel") }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (activeFolderId == target.id) activeFolderId = target.parentFolderId
                        onDeleteVideoFolder(target.id)
                        deleteFolderTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.DangerRed, contentColor = Color.White),
                ) {
                    Text("Delete")
                }
            },
        )
    }

    if (movePacksTargets.isNotEmpty()) {
        val label = if (movePacksTargets.size == 1) {
            movePacksTargets.first().displayName
        } else {
            "${movePacksTargets.size} videos"
        }
        MoveToDialog(
            title = "Move to…",
            subtitle = label,
            itemKind = MoveItemKind.VIDEO,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            initialTab = MoveDestinationTab.VIDEOS,
            initialFolderId = activeFolder?.id,
            accentColor = SubcolabColors.GpuCyan,
            onDismiss = { movePacksTargets = emptyList() },
            onCreateFolder = { tab, name, parentId ->
                when (tab) {
                    MoveDestinationTab.VIDEOS -> onCreateVideoFolder(name, emptyList(), parentId)
                    MoveDestinationTab.PODCASTS -> onCreatePodcastFolder(name, emptyList(), parentId)
                    MoveDestinationTab.AUDIO, MoveDestinationTab.AUDIOBOOKS -> null
                }
            },
            onConfirm = { targetTab, targetFolderId ->
                val targets = movePacksTargets
                movePacksTargets = emptyList()
                targets.forEach { pack ->
                    onMoveVideoPackToDestination(pack.effectiveId, targetTab, targetFolderId)
                }
                if (isSelectMode) {
                    onExitSelectMode()
                }
                val destName = targetTab.label + (targetFolderId?.let { id ->
                    val pool = if (targetTab == MoveDestinationTab.PODCASTS) podcastFolders else videoFolders
                    pool.firstOrNull { it.id == id }?.name?.let { " / $it" }
                }.orEmpty())
                val msg = if (targets.size == 1) {
                    "Moved \"${targets.first().displayName}\" to $destName"
                } else {
                    "Moved ${targets.size} videos to $destName"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@Composable
private fun BatchSubtitleBanner(
    state: BatchSubtitleState,
    isAnyOtherRunning: Boolean,
    isColabSignedIn: Boolean = true,
    onOpenColabAuth: () -> Unit = {},
    onSkipCurrent: () -> Unit,
    onCancelBatch: () -> Unit,
    onRetryFailed: () -> Unit,
    onDismiss: () -> Unit,
) {
    var itemsExpanded by remember(state.startedAtMs) { mutableStateOf(true) }
    val total = state.totalCount.coerceAtLeast(1)
    val progress = (state.doneCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val headerTitle = when {
        state.isRunning -> "Batch Subtitles • ${state.doneCount} / ${state.totalCount}"
        state.isCancelled -> "Batch Cancelled • ${state.completedCount} / ${state.totalCount} done"
        state.failedCount > 0 -> "Batch Finished • ${state.completedCount} done, ${state.failedCount} failed"
        else -> "Batch Complete • ${state.completedCount} / ${state.totalCount} done"
    }
    val headerColor = when {
        state.isRunning -> SubcolabColors.GpuCyan
        state.failedCount > 0 || state.isCancelled -> SubcolabColors.SubtitleYellow
        else -> SubcolabColors.SagePrimary
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceElevated),
        border = BorderStroke(1.2.dp, headerColor.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = SubcolabColors.GpuCyan,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (state.failedCount > 0 || state.isCancelled) Icons.Default.WarningAmber else Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = headerColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headerTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = SubcolabColors.TextPrimary,
                    )
                    val summaryParts = buildList {
                        if (state.completedCount > 0) add("${state.completedCount} done")
                        if (state.failedCount > 0) add("${state.failedCount} failed")
                        if (state.skippedCount > 0) add("${state.skippedCount} skipped")
                        val remaining = (state.totalCount - state.doneCount).coerceAtLeast(0)
                        if (state.isRunning && remaining > 0) add("$remaining remaining")
                    }
                    if (summaryParts.isNotEmpty()) {
                        Text(
                            text = summaryParts.joinToString(" • "),
                            fontSize = 11.sp,
                            color = SubcolabColors.TextSecondary,
                        )
                    }
                }
                IconButton(
                    onClick = { itemsExpanded = !itemsExpanded },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (itemsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (itemsExpanded) "Collapse items" else "Expand items",
                        tint = SubcolabColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (!state.isRunning) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss batch summary",
                            tint = SubcolabColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = headerColor,
                trackColor = SubcolabColors.SurfaceDark,
            )

            if (state.isRunning) {
                val prepLine = state.currentPrepStatus?.takeIf { it.isNotBlank() }
                val gpuLine = state.currentGpuStatus?.takeIf { it.isNotBlank() }
                if (prepLine != null || gpuLine != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (prepLine != null) {
                            Text(
                                text = "Lane 1 (Audio Prep): $prepLine",
                                fontSize = 11.sp,
                                color = SubcolabColors.SkyTextStrong,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (gpuLine != null) {
                            Text(
                                text = "Lane 2 (Subtitles / GPU): $gpuLine",
                                fontSize = 11.sp,
                                color = SubcolabColors.GpuCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (itemsExpanded && state.items.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.items.forEach { item: BatchSubtitleItem ->
                        val statusColor = when (item.status) {
                            BatchItemStatus.COMPLETED -> SubcolabColors.SagePrimary
                            BatchItemStatus.FAILED -> SubcolabColors.DangerRed
                            BatchItemStatus.SKIPPED -> SubcolabColors.SubtitleYellow
                            BatchItemStatus.TRANSLATING -> SubcolabColors.GpuCyan
                            BatchItemStatus.EXTRACTING_AUDIO -> SubcolabColors.SkyTextStrong
                            BatchItemStatus.QUEUED -> SubcolabColors.TextSecondary
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = item.title,
                                fontSize = 11.sp,
                                color = SubcolabColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = when (item.status) {
                                    BatchItemStatus.COMPLETED -> if (item.cueCount > 0) "Done (${item.cueCount})" else "Done"
                                    BatchItemStatus.FAILED -> item.errorMessage?.takeIf { it.isNotBlank() } ?: "Failed"
                                    BatchItemStatus.TRANSLATING, BatchItemStatus.EXTRACTING_AUDIO ->
                                        item.progressText?.takeIf { it.isNotBlank() } ?: item.status.label
                                    else -> item.status.label
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.isRunning) {
                    OutlinedButton(
                        onClick = onSkipCurrent,
                        enabled = !state.currentGpuPackId.isNullOrBlank(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = null,
                            tint = SubcolabColors.SubtitleYellow,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Skip Current",
                            color = SubcolabColors.SubtitleYellow,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onCancelBatch,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.75f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text(
                            text = "Cancel Batch",
                            color = SubcolabColors.DangerRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    val hasBatchAuthFailure = !isColabSignedIn && state.items.any { item ->
                        val msg = item.errorMessage.orEmpty()
                        msg.contains("Sign in to Google Colab", ignoreCase = true) ||
                            msg.contains("Colab session expired", ignoreCase = true)
                    }
                    if (hasBatchAuthFailure) {
                        Button(
                            onClick = onOpenColabAuth,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.SagePrimary,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text(
                                text = "Sign in to Colab",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    if (state.failedCount > 0) {
                        Button(
                            onClick = onRetryFailed,
                            enabled = !isAnyOtherRunning,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.SubtitleYellow,
                                contentColor = SubcolabColors.Obsidian,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Retry Failed (${state.failedCount})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text("Dismiss", fontSize = 11.sp, color = SubcolabColors.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameDownloadedPackDialog(
    pack: SavedPack,
    onDismiss: () -> Unit,
    onConfirmRename: (String) -> Unit,
) {
    var nameInput by remember(pack.effectiveId) { mutableStateOf(pack.displayName) }
    val cleanPreview = remember(nameInput) { MediaStoreSaver.sanitizeFileStem(nameInput) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = SubcolabColors.GpuCyan)
                    Text(
                        text = "Rename Downloaded File",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    text = "Updates the display name and renames saved video, audio, and subtitle files cleanly.",
                    fontSize = 12.sp,
                    color = SubcolabColors.TextSecondary,
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New File Name", fontSize = 12.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
                if (nameInput.isNotBlank()) {
                    Text(
                        text = "Saved stem: $cleanPreview",
                        fontSize = 11.sp,
                        color = SubcolabColors.GpuCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = SubcolabColors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirmRename(cleanPreview) },
                        enabled = nameInput.trim().isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.GpuCyan,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                    ) {
                        Text("Save Name", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}



@Composable
private fun VideoResolutionDialog(
    pack: SavedPack,
    defaultMaxHeight: Int = 720,
    isRunning: Boolean,
    onDismiss: () -> Unit,
    onStartDownload: (maxHeight: Int) -> Unit,
) {
    var selectedHeight by remember {
        mutableIntStateOf(
            pack.videoResolution.takeIf { it in listOf(360, 480, 720, 1080) }
                ?: defaultMaxHeight.takeIf { it in listOf(480, 720, 1080) }
                ?: 720,
        )
    }
    val options = listOf(
        360 to "360p (Compact & Fastest)",
        480 to "480p (Balanced Size)",
        720 to "720p HD (Default)",
        1080 to "1080p Full HD (Largest)",
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Re-download Video",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = pack.displayName,
                    fontSize = 12.sp,
                    color = SubcolabColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                options.forEach { (height, label) ->
                    val availableHint = if (height in pack.availableVideoHeights) " • Available" else ""
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedHeight = height }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedHeight == height,
                            onClick = { selectedHeight = height },
                            colors = RadioButtonDefaults.colors(selectedColor = SubcolabColors.GpuCyan),
                        )
                        Text(text = label + availableHint, color = SubcolabColors.TextPrimary, fontSize = 14.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = SubcolabColors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onStartDownload(selectedHeight) },
                        enabled = !isRunning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.GpuCyan,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                    ) {
                        Text("Download in Background", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleOptionsDialog(
    pack: SavedPack? = null,
    batchCount: Int = 1,
    customModels: List<ColabModelRecipe> = emptyList(),
    whisperJavUnlocked: Boolean = false,
    whisperJavVersion: String = AiModelCatalog.DEFAULT_WHISPERJAV_VERSION,
    defaultSourceLang: String = "auto",
    defaultCleanAudio: Boolean,
    defaultVocalBoost: Boolean = false,
    defaultIncludeOriginal: Boolean = false,
    defaultHighPrecisionBeam: Boolean = false,
    defaultTranscribeModelId: String = AiModelCatalog.DEFAULT_ASR_ID,
    defaultTranslateModelId: String = AiModelCatalog.DEFAULT_TRANSLATE_ID,
    defaultQualityMode: SubtitleQualityMode = SubtitleQualityMode.FAST,
    isRunning: Boolean,
    onDismiss: () -> Unit,
    onPickAllLanguages: (setter: (String) -> Unit) -> Unit,
    onStartRetranslate: (SubtitleRetranslateOptions) -> Unit,
) {
    val isBatch = batchCount > 1
    var lang by remember {
        mutableStateOf(
            if (isBatch) defaultSourceLang.ifBlank { "auto" }
            else pack?.sourceLang?.ifBlank { "auto" } ?: defaultSourceLang.ifBlank { "auto" },
        )
    }
    var transcribeModelId by remember {
        mutableStateOf(
            AiModelCatalog.normalizeAsrModelId(
                defaultTranscribeModelId,
                customModels,
                includeWhisperJav = whisperJavUnlocked,
            ),
        )
    }
    var translateModelId by remember {
        mutableStateOf(AiModelCatalog.normalizeTranslateModelId(defaultTranslateModelId, customModels))
    }
    var qualityMode by remember { mutableStateOf(defaultQualityMode) }
    var cleanAudio by remember { mutableStateOf(defaultCleanAudio) }
    var vocalBoost by remember { mutableStateOf(defaultVocalBoost) }
    var includeOriginal by remember { mutableStateOf(defaultIncludeOriginal) }
    var highPrecisionBeam by remember {
        mutableStateOf((!isBatch && pack?.hasSubtitles == true) || defaultHighPrecisionBeam)
    }
    var promptText by remember { mutableStateOf("") }

    val transcribeRecipes = remember(customModels, whisperJavUnlocked, whisperJavVersion) {
        AiModelCatalog.transcribeModels(
            customModels,
            includeWhisperJav = whisperJavUnlocked,
            whisperJavVersion = whisperJavVersion,
        )
    }
    val translateRecipes = remember(customModels) { AiModelCatalog.translateModels(customModels) }
    val activeAsrRecipe = AiModelCatalog.findRecipe(
        transcribeModelId,
        customModels,
        includeWhisperJav = whisperJavUnlocked,
        whisperJavVersion = whisperJavVersion,
    )
    val effectiveTranslateId = AiModelCatalog.resolveEffectiveTranslateModelId(
        asrModelId = transcribeModelId,
        requestedTranslateModelId = translateModelId,
        customModels = customModels,
    )
    val effectiveTranslateRecipe = AiModelCatalog.findRecipe(effectiveTranslateId, customModels)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = SubcolabColors.SubtitleYellow)
                    Text(
                        text = when {
                            isBatch -> "Generate Subtitles ($batchCount Videos)"
                            pack?.hasSubtitles == true -> "Download Again / Improve Subtitles"
                            else -> "Generate Subtitles"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                // Language selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Source Language", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { onPickAllLanguages { lang = it } }) {
                        Text("Browse All ~99", color = SubcolabColors.GpuCyan, fontSize = 12.sp)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WhisperLanguages.quickChips.forEach { item ->
                        FilterChip(
                            selected = lang.equals(item.code, ignoreCase = true),
                            onClick = { lang = item.code },
                            label = { Text(item.code, fontSize = 12.sp) },
                        )
                    }
                    if (WhisperLanguages.quickChips.none { it.code.equals(lang, ignoreCase = true) }) {
                        FilterChip(
                            selected = true,
                            onClick = { onPickAllLanguages { lang = it } },
                            label = { Text(lang, fontSize = 12.sp) },
                        )
                    }
                }

                // Dual Transcribe (ASR) Model Picker
                Text("Transcribe (ASR) Model", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    transcribeRecipes.forEach { recipe ->
                        val badge = buildList {
                            if (recipe.version.isNotBlank()) add("v${recipe.version.removePrefix("v")}")
                            if (recipe.speedNote.isNotBlank()) add(recipe.speedNote)
                            if (recipe.isJapaneseOnly) add("JA")
                            if (!recipe.uncensored) add("CENSORED")
                        }.joinToString(" • ")
                        FilterChip(
                            selected = transcribeModelId.equals(recipe.id, ignoreCase = true),
                            onClick = { transcribeModelId = recipe.id },
                            label = {
                                Text(
                                    text = if (badge.isNotEmpty()) "${recipe.displayName} ($badge)" else recipe.displayName,
                                    fontSize = 11.sp,
                                )
                            },
                        )
                    }
                }

                // Dual Translate Model Picker (shown only when user has added custom Translate models)
                if (AiModelCatalog.hasCustomTranslateModels(customModels)) {
                    Text("Translate Model", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (activeAsrRecipe?.asrOnlyRequiresTranslator == true &&
                        translateModelId == AiModelCatalog.BUILT_IN_TRANSLATE_ID
                    ) {
                        Text(
                            text = "Auto-paired for ${activeAsrRecipe.displayName}: ${effectiveTranslateRecipe?.displayName ?: effectiveTranslateId}",
                            fontSize = 11.sp,
                            color = SubcolabColors.GpuCyan,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        translateRecipes.forEach { recipe ->
                            val badge = buildList {
                                if (recipe.version.isNotBlank()) add("v${recipe.version.removePrefix("v")}")
                                if (recipe.speedNote.isNotBlank()) add(recipe.speedNote)
                                if (!recipe.uncensored) add("CENSORED")
                            }.joinToString(" • ")
                            FilterChip(
                                selected = translateModelId.equals(recipe.id, ignoreCase = true),
                                onClick = { translateModelId = recipe.id },
                                label = {
                                    Text(
                                        text = if (badge.isNotEmpty()) "${recipe.displayName} ($badge)" else recipe.displayName,
                                        fontSize = 11.sp,
                                    )
                                },
                            )
                        }
                    }
                }

                Text("Gemini Quality Priority", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SubtitleQualityMode.entries.forEach { mode ->
                        FilterChip(
                            selected = qualityMode == mode,
                            onClick = { qualityMode = mode },
                            label = { Text(mode.label, fontSize = 11.sp) },
                        )
                    }
                }

                val dialogBeamApplicable = AiModelCatalog.isFasterWhisperAdapter(transcribeModelId, customModels)
                // Audio / Accuracy Toggles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { cleanAudio = !cleanAudio },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Clean Audio", fontSize = 13.sp, color = SubcolabColors.TextPrimary)
                        Text("Noise reduction + loudness boost (Colab models & Gemini)", fontSize = 11.sp, color = SubcolabColors.TextSecondary)
                    }
                    Switch(
                        checked = cleanAudio,
                        onCheckedChange = { cleanAudio = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = SubcolabColors.GpuCyan),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vocalBoost = !vocalBoost },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Vocal Boost / Cut Music", fontSize = 13.sp, color = SubcolabColors.TextPrimary)
                        Text("Isolates voice frequencies over BGM (Colab models & Gemini)", fontSize = 11.sp, color = SubcolabColors.TextSecondary)
                    }
                    Switch(
                        checked = vocalBoost,
                        onCheckedChange = { vocalBoost = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = SubcolabColors.GpuCyan),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (dialogBeamApplicable) Modifier.clickable { highPrecisionBeam = !highPrecisionBeam } else Modifier),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "High-Precision Beam Search (Whisper models only)",
                            fontSize = 13.sp,
                            color = if (dialogBeamApplicable) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary,
                        )
                        Text(
                            text = if (dialogBeamApplicable) {
                                "Beam width 8 + higher patience on Colab Whisper"
                            } else {
                                "Disabled — ${activeAsrRecipe?.displayName ?: transcribeModelId} is not Whisper"
                            },
                            fontSize = 11.sp,
                            color = SubcolabColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = highPrecisionBeam,
                        enabled = dialogBeamApplicable,
                        onCheckedChange = { highPrecisionBeam = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = SubcolabColors.SubtitleYellow),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Include Original Language Subtitles", fontSize = 13.sp, color = SubcolabColors.TextPrimary)
                        Text("Also transcribe & save original-language .ass", fontSize = 11.sp, color = SubcolabColors.TextSecondary)
                    }
                    Switch(
                        checked = includeOriginal,
                        onCheckedChange = { includeOriginal = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = SubcolabColors.SubtitleYellow),
                    )
                }

                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Context / Character Names (Optional)", fontSize = 12.sp) },
                    placeholder = { Text("e.g. Ryu Sun-jae, Im Sol, Eclipse band", fontSize = 12.sp) },
                    singleLine = true,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = SubcolabColors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onStartRetranslate(
                                SubtitleRetranslateOptions(
                                    sourceLang = lang.ifBlank { "auto" },
                                    cleanAudio = cleanAudio,
                                    vocalBoost = vocalBoost,
                                    includeOriginal = includeOriginal,
                                    modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(transcribeModelId)),
                                    beamSize = if (highPrecisionBeam) 8 else 5,
                                    initialPrompt = promptText.trim(),
                                    qualityMode = qualityMode,
                                    transcribeModelId = transcribeModelId,
                                    translateModelId = translateModelId,
                                ),
                            )
                        },
                        enabled = !isRunning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SubtitleYellow,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                    ) {
                        Text(
                            text = if (isBatch) "Start Batch ($batchCount)" else "Run in Background",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateVaultPinBeforeHideDialog(
    videoTitle: String,
    onDismiss: () -> Unit,
    onConfirmPinAndHide: (String) -> Boolean,
) {
    var pinInput by remember { mutableStateOf("") }
    var confirmInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = SubcolabColors.SubtitleYellow)
                    Text("Set Hidden Video Vault PIN", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "Create a 4–8 digit PIN before hiding \"$videoTitle\".",
                    fontSize = 12.sp,
                    color = SubcolabColors.TextSecondary,
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        pinInput = it.filter(Char::isDigit).take(8)
                        errorMsg = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                OutlinedTextField(
                    value = confirmInput,
                    onValueChange = {
                        confirmInput = it.filter(Char::isDigit).take(8)
                        errorMsg = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Confirm PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                errorMsg?.let { Text(it, color = SubcolabColors.DangerRed, fontSize = 12.sp) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = SubcolabColors.TextSecondary) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            when {
                                !VaultPinCrypto.isValidPinFormat(pinInput) -> errorMsg = "PIN must be 4–8 digits."
                                pinInput != confirmInput -> errorMsg = "PINs do not match."
                                !onConfirmPinAndHide(pinInput) -> errorMsg = "Failed to save PIN."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SubtitleYellow,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                    ) {
                        Text("Save PIN & Hide", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeAudioPreFiltersSection(
    cleanAudio: Boolean,
    onCleanAudioChange: (Boolean) -> Unit,
    vocalBoost: Boolean,
    onVocalBoostChange: (Boolean) -> Unit,
    highPrecisionBeam: Boolean,
    onHighPrecisionBeamChange: (Boolean) -> Unit,
    beamApplicable: Boolean = true,
) {
    Surface(
        color = SubcolabColors.SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HomePreFilterToggleRow(
                title = "Clean Audio",
                subtitle = "Noise reduction + loudness boost (Colab models & Gemini)",
                checked = cleanAudio,
                activeColor = SubcolabColors.GpuCyan,
                onCheckedChange = onCleanAudioChange,
            )
            HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.35f))
            HomePreFilterToggleRow(
                title = "Vocal Boost / Cut Music",
                subtitle = "Isolates voice over BGM (Colab models & Gemini)",
                checked = vocalBoost,
                activeColor = SubcolabColors.GpuCyan,
                onCheckedChange = onVocalBoostChange,
            )
            HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.35f))
            HomePreFilterToggleRow(
                title = "High-Precision Beam Search (Whisper models only)",
                subtitle = if (beamApplicable) {
                    "Beam width 8 + higher patience on Colab Whisper"
                } else {
                    "Disabled — active model in Settings is not Whisper"
                },
                checked = highPrecisionBeam,
                activeColor = SubcolabColors.SubtitleYellow,
                enabled = beamApplicable,
                onCheckedChange = onHighPrecisionBeamChange,
            )
        }
    }
}

@Composable
private fun HomePreFilterToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    activeColor: Color,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable { onCheckedChange(!checked) } else Modifier)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        ) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary,
            )
            Text(
                text = subtitle,
                fontSize = 10.sp,
                color = SubcolabColors.TextSecondary,
                lineHeight = 13.sp,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = activeColor),
        )
    }
}

@Composable
private fun FfmpegActiveTabContent(
    jobState: FfmpegJobState,
    onCancelJob: () -> Unit,
    onDismissError: () -> Unit,
    onOpenEditor: () -> Unit,
) {
    val isFailed = jobState.status == FfmpegJobStatus.FAILED
    val accentColor = if (isFailed) SubcolabColors.DangerRed else SubcolabColors.AccentFfmpeg
    val displayPercent = if (isFailed) 0 else (jobState.progress.coerceIn(0f, 0.99f) * 100f).toInt()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = if (isFailed) Icons.Rounded.ErrorOutline else Icons.Rounded.ContentCut,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(18.dp),
                        )
                        Surface(
                            color = accentColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = jobState.mode.badgeLabel,
                                color = accentColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(
                        text = if (isFailed) "Failed" else "$displayPercent%",
                        color = accentColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (jobState.isRunning) {
                    LinearProgressIndicator(
                        progress = { jobState.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = accentColor,
                        trackColor = SubcolabColors.Obsidian,
                    )
                }

                val statusLabel = jobState.statusText.ifBlank {
                    if (isFailed) "FFmpeg job failed" else "Processing media..."
                }
                Text(
                    text = statusLabel,
                    color = SubcolabColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )

                if (!jobState.thermalWarning.isNullOrBlank()) {
                    Surface(
                        color = SubcolabColors.SubtitleYellow.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = SubcolabColors.SubtitleYellow,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = jobState.thermalWarning,
                                color = SubcolabColors.SubtitleYellow,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                }

                if (isFailed) {
                    jobState.errorMessage?.takeIf { it.isNotBlank() }?.let { errMsg ->
                        val reasonSuffix = jobState.cancelReason
                            ?.takeIf { !it.isUserInitiated && !errMsg.contains(it.logLabel) }
                            ?.let { "\nReason: ${it.logLabel}" }
                            .orEmpty()
                        Surface(
                            color = SubcolabColors.DangerRed.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = errMsg + reasonSuffix,
                                color = SubcolabColors.DangerRed,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                if (jobState.outputNames.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = if (jobState.outputNames.size == 1) "Output" else "Outputs (${jobState.outputNames.size})",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        jobState.outputNames.take(8).forEach { name ->
                            Text(
                                text = name,
                                color = SubcolabColors.TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (jobState.clipLabels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = if (jobState.clipLabels.size == 1) "Segment / Clip" else "Clips / Segments (${jobState.clipLabels.size})",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        jobState.clipLabels.take(10).forEachIndexed { idx, label ->
                            Text(
                                text = "${idx + 1}. $label",
                                color = SubcolabColors.TextSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (jobState.clipLabels.size > 10) {
                            Text(
                                text = "+${jobState.clipLabels.size - 10} more",
                                color = SubcolabColors.TextSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (jobState.isRunning) {
                        OutlinedButton(
                            onClick = onCancelJob,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = "Cancel",
                                color = SubcolabColors.DangerRed,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (isFailed) {
                        OutlinedButton(
                            onClick = onDismissError,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = "Dismiss",
                                color = SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    Button(
                        onClick = onOpenEditor,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.AccentFfmpeg,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = "Open Editor",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTopTabItem(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    accentColor: Color,
    compactVertical: Boolean,
    showSpinner: Boolean = false,
    onClick: () -> Unit,
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) accentColor else SubcolabColors.TextSecondary,
        animationSpec = tween(200),
        label = "home_tab_content_color",
    )
    val pillBackground by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(200),
        label = "home_tab_pill_bg",
    )
    val pillBorder by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.40f) else Color.Transparent,
        animationSpec = tween(200),
        label = "home_tab_pill_border",
    )

    Tab(
        selected = selected,
        onClick = onClick,
        selectedContentColor = accentColor,
        unselectedContentColor = SubcolabColors.TextSecondary,
    ) {
        if (compactVertical) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 3.dp, vertical = 5.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(pillBackground)
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = contentColor,
                        modifier = Modifier.size(17.dp),
                    )
                    Text(
                        text = label,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Surface(
                color = pillBackground,
                shape = RoundedCornerShape(10.dp),
                border = if (selected) BorderStroke(1.dp, pillBorder) else null,
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (showSpinner) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp,
                            color = contentColor,
                        )
                    } else {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = contentColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * Isolates live `pagerState` offset reads so only the stationary Audio header recomposes
 * while sliding between `Audio` sub-tabs or across the `Podcasts <-> Audio(RECENT)` boundary.
 * Returns without composing when completely off-screen (on `Podcasts` or further left).
 */
@Composable
private fun AudioSubTabHeaderOverlay(
    pagerState: PagerState,
    pages: List<PagerDestination>,
    uiState: AudioTabUiState,
    onHeightMeasuredPx: (Int) -> Unit,
    onSelectSubTab: (AudioBrowseMode) -> Unit,
    onAddMusicClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val translationFraction by remember(pagerState, pages) {
        derivedStateOf {
            UnifiedPagerLayout.audioHeaderTranslationFraction(
                currentPage = pagerState.currentPage,
                currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
                pages = pages,
            )
        }
    }
    val fraction = translationFraction ?: return
    val continuousSubIdx by remember(pagerState, pages) {
        derivedStateOf {
            UnifiedPagerLayout.audioSubTabContinuousIndex(
                currentPage = pagerState.currentPage,
                currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
                pages = pages,
            )
        }
    }
    AudioSubTabHeader(
        uiState = uiState,
        continuousSubTabIndex = continuousSubIdx,
        onSelectSubTab = onSelectSubTab,
        onAddMusicClick = onAddMusicClick,
        modifier = modifier
            .onSizeChanged { size ->
                if (size.height > 0) onHeightMeasuredPx(size.height)
            }
            .graphicsLayer {
                translationX = fraction * size.width
            },
    )
}


