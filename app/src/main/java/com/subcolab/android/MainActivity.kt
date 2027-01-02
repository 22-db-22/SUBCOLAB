package com.subcolab.android

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.subcolab.android.media.ClipMediaInfo
import com.subcolab.android.model.JobPhase
import com.subcolab.android.model.SettingsTarget
import com.subcolab.android.model.WorkflowMode
import com.subcolab.android.service.FfmpegJobStatus
import com.subcolab.android.service.SubcolabForegroundService
import com.subcolab.android.ui.MainViewModel
import com.subcolab.android.ui.components.DebugLogsDialog
import com.subcolab.android.ui.screens.HomeScreen
import com.subcolab.android.ui.screens.PlayerScreen
import com.subcolab.android.ui.screens.SettingsScreen
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.ui.theme.SubcolabTheme
import com.subcolab.android.ui.theme.isSubcolabDarkTheme
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.SavedMediaResult
import com.subcolab.android.vault.VaultOriginalDeleteResult
import kotlinx.coroutines.flow.distinctUntilChanged

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_PLAYER = "com.subcolab.android.extra.OPEN_PLAYER"
        const val EXTRA_OPEN_AUDIO = "com.subcolab.android.extra.OPEN_AUDIO"
        const val EXTRA_OPEN_VIDEOS = "com.subcolab.android.extra.OPEN_VIDEOS"
        const val EXTRA_HIGHLIGHT_PACK_ID = "com.subcolab.android.extra.HIGHLIGHT_PACK_ID"
        const val EXTRA_PRESELECT_PACK_IDS = "com.subcolab.android.extra.PRESELECT_PACK_IDS"
        const val EXTRA_SWITCH_QUEUE_ID = "com.subcolab.android.extra.SWITCH_QUEUE_ID"
        const val EXTRA_REQUEST_VIDEO_PERMISSION = "com.subcolab.android.extra.REQUEST_VIDEO_PERMISSION"
        const val EXTRA_PROMPT_IN_APP_PICKER_NAME = "com.subcolab.android.extra.PROMPT_IN_APP_PICKER_NAME"
        const val EXTRA_OPEN_FFMPEG_TAB = "com.subcolab.android.extra.OPEN_FFMPEG_TAB"

        fun createOpenPlayerIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_OPEN_PLAYER, true)
            }
        }

        fun createOpenAudioIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_AUDIO, true)
            }
        }

        fun createOpenVideosIntent(
            context: Context,
            highlightPackId: String? = null,
            preselectPackIds: List<String> = emptyList(),
            requestVideoPermission: Boolean = false,
            promptInAppPickerName: String? = null,
        ): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_VIDEOS, true)
                if (!highlightPackId.isNullOrBlank()) {
                    putExtra(EXTRA_HIGHLIGHT_PACK_ID, highlightPackId)
                }
                if (preselectPackIds.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_PRESELECT_PACK_IDS, ArrayList(preselectPackIds))
                }
                if (requestVideoPermission) {
                    putExtra(EXTRA_REQUEST_VIDEO_PERMISSION, true)
                }
                if (!promptInAppPickerName.isNullOrBlank()) {
                    putExtra(EXTRA_PROMPT_IN_APP_PICKER_NAME, promptInAppPickerName)
                }
            }
        }

        fun createSwitchToQueuedIntent(context: Context, queueId: String): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_SWITCH_QUEUE_ID, queueId)
            }
        }

        fun createOpenFfmpegTabIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_FFMPEG_TAB, true)
            }
        }
    }

    private val viewModel: MainViewModel by viewModels()
    private var openPlayerSignal by mutableStateOf(false)
    private var openAudioTabSignal by mutableIntStateOf(0)
    private var openVideosTabSignal by mutableIntStateOf(0)
    private var openFfmpegTabSignal by mutableIntStateOf(0)
    private var preselectVideoPackIdsSignal by mutableStateOf<List<String>>(emptyList())
    private var promptInAppPickerNameSignal by mutableStateOf<String?>(null)
    private var switchQueueIdSignal by mutableStateOf<String?>(null)
    private var isInPipMode by mutableStateOf(false)
    private var currentRoute by mutableStateOf("home")
    private var isAudioTabSelectedInHome by mutableStateOf(false)
    private var hasRequestedAudioPermission by mutableStateOf(false)
    private var scrollSnapshotProvider: (() -> Map<String, com.subcolab.android.model.ListScrollPosition>)? = null

    private val startupPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val videoPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (results[videoPerm] == true) {
            viewModel.refreshLocalMediaPacksAfterPermissionGrant()
        }
        val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (results[audioPerm] == true) {
            viewModel.rescanAudioLibrary()
        }
    }

    private val videoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.refreshLocalMediaPacksAfterPermissionGrant()
            Toast.makeText(this, "Video storage access enabled.", Toast.LENGTH_SHORT).show()
        }
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.rescanAudioLibrary()
        }
    }

    private val vaultDeleteLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.setVaultDeletePromptActive(false)
        if (result.resultCode == RESULT_OK) {
            Toast.makeText(this, "Original media removed & hidden safely in vault.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(
                this,
                "Saved inside vault, but original file removal was skipped by system.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun launchVaultMediaStoreDelete(uris: List<Uri>) {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        viewModel.setVaultDeletePromptActive(true)
        runCatching {
            val pendingIntent = MediaStore.createDeleteRequest(contentResolver, uris)
            vaultDeleteLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
        }.onFailure { err ->
            viewModel.setVaultDeletePromptActive(false)
            Toast.makeText(this, "Moved to vault (original cleanup: ${err.message})", Toast.LENGTH_SHORT).show()
        }
    }

    private val storageDeleteLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.rescanAudioLibrary()
        if (result.resultCode == RESULT_OK) {
            Toast.makeText(this, "Deleted file from device storage.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Removed from SUBCOLAB (device file kept).", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchStorageMediaStoreDelete(uris: List<Uri>) {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val pendingIntent = MediaStore.createDeleteRequest(contentResolver, uris)
            storageDeleteLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
        }.onFailure { err ->
            Toast.makeText(this, "Removed from SUBCOLAB (device cleanup: ${err.message})", Toast.LENGTH_SHORT).show()
        }
    }

    private val exportLogsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            val ok = viewModel.writeLogReportToUri(uri)
            Toast.makeText(
                this,
                if (ok) "Diagnostic logs saved (.txt)" else "Could not write log file",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private var pendingTranscriptExportContent: String? = null
    private val exportTranscriptLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val content = pendingTranscriptExportContent
        pendingTranscriptExportContent = null
        if (uri != null && !content.isNullOrBlank()) {
            val ok = viewModel.writeTranscriptToUri(uri, content)
            Toast.makeText(
                this,
                if (ok) "Transcript saved (.txt)" else "Could not save transcript file",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                scrim = android.graphics.Color.TRANSPARENT,
                darkScrim = android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                scrim = android.graphics.Color.TRANSPARENT,
                darkScrim = android.graphics.Color.TRANSPARENT,
            ),
        )
        val launchVideoPermFromIntent = intent?.getBooleanExtra(EXTRA_REQUEST_VIDEO_PERMISSION, false) == true
        runCatching { requestStartupPermissionsIfNeeded(includeVideo = true) }
        runCatching { handleIncomingIntent(intent, allowPermissionLaunch = !launchVideoPermFromIntent) }

        val app = application as SubcolabApp

        setContent {
            val settings by viewModel.settings.collectAsState()
            val keepScreenAwake by viewModel.keepScreenAwake.collectAsState()
            val enginesReady by app.enginesReady.collectAsState()
            val isDarkTheme = isSubcolabDarkTheme(settings.themeMode)

            SubcolabTheme(themeMode = settings.themeMode) {
                val rootView = LocalView.current
                LaunchedEffect(keepScreenAwake, currentRoute) {
                    if (keepScreenAwake || currentRoute == "player") {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
                LaunchedEffect(currentRoute, isAudioTabSelectedInHome) {
                    val onAudioTab = currentRoute == "home" && isAudioTabSelectedInHome
                    SubcolabApp.setAudioTabSelected(onAudioTab)
                    if (onAudioTab && !hasRequestedAudioPermission) {
                        hasRequestedAudioPermission = true
                        requestAudioPermissionIfNeeded()
                    }
                }
                LaunchedEffect(currentRoute, isDarkTheme) {
                    val isLightBars = !isDarkTheme && currentRoute != "player"
                    val insetsController = WindowCompat.getInsetsController(window, rootView)
                    insetsController.isAppearanceLightStatusBars = isLightBars
                    insetsController.isAppearanceLightNavigationBars = isLightBars
                    if (currentRoute != "player") {
                        runCatching {
                            val lp = window.attributes
                            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                window.attributes = lp
                            }
                        }
                    }
                }

                Crossfade(
                    targetState = enginesReady,
                    animationSpec = tween(durationMillis = 280),
                    label = "startup_crossfade",
                ) { ready ->
                    if (!ready) {
                        StartupLoadingScreen()
                    } else {
                        val navController = rememberNavController()
                        val navBackStackEntry by navController.currentBackStackEntryAsState()
                        val navRoute = navBackStackEntry?.destination?.route ?: "home"
                        LaunchedEffect(navRoute) {
                            currentRoute = navRoute
                        }
                        val navigateToPlayer: () -> Unit = {
                            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            if (navController.currentDestination?.route != "player") {
                                navController.navigate("player") {
                                    launchSingleTop = true
                                }
                            }
                        }
                        val urlInput by viewModel.urlInput.collectAsState()
                        val selectedLang by viewModel.selectedLang.collectAsState()
                        val selectedLocalVideoUri by viewModel.selectedLocalVideoUri.collectAsState()
                        val selectedLocalVideoName by viewModel.selectedLocalVideoName.collectAsState()
                        val clipDraft by viewModel.clipDraft.collectAsState()
                        val jobState by viewModel.jobState.collectAsState()
                        val batchSubtitleState by viewModel.batchSubtitleState.collectAsState()
                        val playerJobState by viewModel.playerState.collectAsState()
                        val liveSrtRevision by viewModel.liveSrtRevision.collectAsState()
                        val playerSrtRevision by viewModel.playerSrtRevision.collectAsState()
                        val musicState by remember(viewModel) {
                            viewModel.musicState.distinctUntilChanged { old, new ->
                                old.copy(positionMs = 0L) == new.copy(positionMs = 0L)
                            }
                        }.collectAsState(initial = viewModel.musicState.value)
                        val audioTracks by viewModel.audioTracks.collectAsState()
                        val videoPodcastTracks by viewModel.videoPodcastTracks.collectAsState()
                        val podcastFolders by viewModel.podcastFolders.collectAsState()
                        val videoFolders by viewModel.videoFolders.collectAsState()
                        val jobLaneStatus = remember(jobState.phase, jobState.activePackId, batchSubtitleState.isRunning) {
                            app.coordinator.getJobLaneStatus()
                        }
                        val recentAudioTracks by viewModel.recentAudioTracks.collectAsState()
                        val podcastResumeStates by viewModel.podcastResumeStates.collectAsState()
                        val podcastPositionsMs by viewModel.podcastPositionsMs.collectAsState()
                        val audioScanStatus by viewModel.audioScanStatus.collectAsState()
                        val trackLyricsStates by viewModel.trackLyricsStates.collectAsState()
                        val libraryPrefs by viewModel.libraryPrefs.collectAsState()
                        val audiobookSyncState by viewModel.audiobookSyncState.collectAsState()
                        val customModels by viewModel.customModels.collectAsState()
                        val isVaultUnlocked by viewModel.isVaultUnlocked.collectAsState()
                        val highlightedVideoPackId by viewModel.highlightedVideoPackId.collectAsState()
                        val geminiRegistry by viewModel.geminiRegistry.collectAsState()
                        val authState by viewModel.authState.collectAsState()
                        val lastCrashText by viewModel.lastCrashText.collectAsState()
                        val debugLogs by viewModel.debugLogs.collectAsState()
                        val formatProbeState by viewModel.formatProbeState.collectAsState()
                        val ffmpegJobState by app.ffmpegJobManager.state.collectAsState()
                        LaunchedEffect(ffmpegJobState.status, ffmpegJobState.completionSeq) {
                            if (ffmpegJobState.status == FfmpegJobStatus.SUCCEEDED &&
                                app.ffmpegJobManager.consumeCompletionEvent(ffmpegJobState.completionSeq)
                            ) {
                                val first = ffmpegJobState.savedOutcomes.firstOrNull()?.outputFileName
                                    ?: ffmpegJobState.outputNames.firstOrNull()
                                val msg = if (ffmpegJobState.savedOutcomes.size > 1) {
                                    "FFmpeg saved ${ffmpegJobState.savedOutcomes.size} files"
                                } else if (!first.isNullOrBlank()) {
                                    "FFmpeg saved: $first"
                                } else {
                                    "FFmpeg job finished"
                                }
                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                        DisposableEffect(viewModel) {
                            app.musicController.setVideoPodcastHandoffCallback { vpTrack ->
                                val packId = vpTrack.packId ?: return@setVideoPodcastHandoffCallback false
                                if (viewModel.openSavedPackInPlayer(packId)) {
                                    viewModel.dismissReadyPrompt()
                                    SubcolabForegroundService.cancelReadyNotification(this@MainActivity)
                                    navigateToPlayer()
                                    true
                                } else {
                                    false
                                }
                            }
                            onDispose {
                                app.musicController.setVideoPodcastHandoffCallback(null)
                            }
                        }
                        var showDebugLogsDialog by remember { mutableStateOf(false) }
                        var pendingSettingsTarget by remember { mutableStateOf(SettingsTarget.NONE) }
                        val handleDownloadLogsTxt: () -> SavedMediaResult? = {
                            val saved = viewModel.exportLogsAsTxt()
                            if (saved != null) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Saved ${saved.displayPath}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                exportLogsLauncher.launch(AppLogger.buildExportFileName())
                            }
                            saved
                        }

                        val hasPlayableMedia = jobState.playableVideoSource != null || jobState.playableChunks.isNotEmpty()
                        var autoOpenedJobKey by remember { mutableStateOf<String?>(null) }

                        // Switch to a queued video when user taps "Watch Now" on its top Android notification
                        LaunchedEffect(switchQueueIdSignal) {
                            val queueId = switchQueueIdSignal ?: return@LaunchedEffect
                            switchQueueIdSignal = null
                            if (viewModel.switchToQueuedOffer(this@MainActivity, queueId)) {
                                navigateToPlayer()
                            }
                        }

                        // Open player when user taps "Watch Now" on Ready notification
                        LaunchedEffect(openPlayerSignal, hasPlayableMedia) {
                            if (openPlayerSignal && hasPlayableMedia) {
                                openPlayerSignal = false
                                viewModel.onPlayerOpened(this@MainActivity)
                                navigateToPlayer()
                            }
                        }

                        // Auto-open PlayerScreen once initial subtitles arrive in Watch Now (non-queued jobs only!)
                        LaunchedEffect(
                            settings.autoOpenPlayerOnReady,
                            jobState.phase,
                            jobState.isPlayerReady,
                            jobState.isActiveJobQueued,
                            jobState.isLiveStreaming,
                            jobState.playableVideoSource,
                            jobState.playableChunks.size,
                            jobState.cueCount,
                            jobState.mode,
                            jobState.activePackId,
                            jobState.currentUrl,
                        ) {
                            val activePhaseOk = jobState.phase !in setOf(
                                JobPhase.IDLE,
                                JobPhase.CANCELLED,
                                JobPhase.ERROR,
                            )
                            val activeKey = "${jobState.activePackId ?: "done"}|${jobState.currentUrl}"
                            if (!jobState.isPlayerReady || !activePhaseOk) {
                                autoOpenedJobKey = null
                            } else if (settings.autoOpenPlayerOnReady &&
                                activePhaseOk &&
                                !jobState.isActiveJobQueued &&
                                jobState.mode == WorkflowMode.WATCH_NOW &&
                                hasPlayableMedia &&
                                jobState.cueCount > 0 &&
                                navRoute == "home" &&
                                autoOpenedJobKey != activeKey
                            ) {
                                autoOpenedJobKey = activeKey
                                viewModel.onPlayerOpened(this@MainActivity)
                                navigateToPlayer()
                            }
                        }

                        NavHost(navController = navController, startDestination = "home") {
                            composable("home") {
                                HomeScreen(
                                    urlInput = urlInput,
                                    selectedLang = selectedLang,
                                    selectedLocalVideoUri = selectedLocalVideoUri,
                                    selectedLocalVideoName = selectedLocalVideoName,
                                    clipDraft = clipDraft,
                                    jobState = jobState,
                                    authState = authState,
                                    settings = settings,
                                    lastCrashText = lastCrashText,
                                    onUrlChange = viewModel::setUrlInput,
                                    onSelectLang = viewModel::setSelectedLang,
                                    onClipDraftChange = viewModel::updateClipDraft,
                                    onStartWatchNowJob = { cleanAudio, vocalBoost, highPrecisionBeam ->
                                        viewModel.startWatchNowJob(
                                            cleanAudio = cleanAudio,
                                            vocalBoost = vocalBoost,
                                            highPrecisionBeam = highPrecisionBeam,
                                        )
                                    },
                                    onStartDownloadJob = { cleanAudio, vocalBoost, highPrecisionBeam ->
                                        viewModel.startDownloadJob(
                                            cleanAudio = cleanAudio,
                                            vocalBoost = vocalBoost,
                                            highPrecisionBeam = highPrecisionBeam,
                                        )
                                    },
                                    onStartDirectVideoJob = viewModel::startDirectVideoJob,
                                    onStartDirectAudioJob = viewModel::startDirectAudioJob,
                                    formatProbeState = formatProbeState,
                                    onProbeFormats = { viewModel.probeFormatsForUrl() },
                                    onSetProcessingEngine = viewModel::setProcessingEngine,
                                    onSetSubtitleQualityMode = viewModel::setSubtitleQualityMode,
                                    onSetTranscribeModel = viewModel::setTranscribeModel,
                                    onSetTranslateModel = viewModel::setTranslateModel,
                                    onPickLocalVideo = viewModel::selectLocalVideo,
                                    onClearLocalVideo = viewModel::clearSelectedLocalVideo,
                                    onStartLocalVideoJob = { cleanAudio, vocalBoost, highPrecisionBeam ->
                                        viewModel.startLocalVideoJob(
                                            cleanAudio = cleanAudio,
                                            vocalBoost = vocalBoost,
                                            highPrecisionBeam = highPrecisionBeam,
                                        )
                                    },
                                    onPrepareNewLink = viewModel::prepareNewLink,
                                    onCancelJob = viewModel::cancelCurrentJob,
                                    onSkipCurrentJob = viewModel::skipCurrentDownload,
                                    onCancelAllJobs = viewModel::cancelAllJobs,
                                    onClearCancelledPacks = viewModel::clearCancelledAndErrorPacks,
                                    onResumeFailedPack = viewModel::resumeFailedPackDownload,
                                    onStopT4Gpu = viewModel::closeColabRuntimeManually,
                                    onOpenPlayer = {
                                        viewModel.onPlayerOpened(this@MainActivity)
                                        navigateToPlayer()
                                    },
                                    onRedownloadPackVideo = viewModel::redownloadPackVideo,
                                    onRenameSavedPack = viewModel::renameSavedPack,
                                    onRetranslatePackSubtitles = viewModel::retranslatePackSubtitles,
                                    onPlaySavedPack = { packId ->
                                        if (viewModel.openSavedPackInPlayer(packId)) {
                                            viewModel.dismissReadyPrompt()
                                            SubcolabForegroundService.cancelReadyNotification(this@MainActivity)
                                            navigateToPlayer()
                                        } else if (viewModel.isPackMissingVideoPermission(packId)) {
                                            requestVideoPermissionIfNeeded()
                                        } else {
                                            val target = viewModel.jobState.value.savedPacks.firstOrNull { it.effectiveId == packId }
                                            if (target?.isLocalVideo == true) {
                                                promptInAppPickerNameSignal = target.displayName
                                            }
                                        }
                                    },
                                    onDeleteSavedPack = { packId, alsoDeleteFromDeviceStorage ->
                                        viewModel.deleteSavedPack(packId, alsoDeleteFromDeviceStorage) { outcome ->
                                            val pending = outcome.pendingSystemDeleteUris.mapNotNull {
                                                runCatching { Uri.parse(it) }.getOrNull()
                                            }
                                            if (pending.isNotEmpty()) {
                                                launchStorageMediaStoreDelete(pending)
                                            } else if (outcome.message.isNotBlank()) {
                                                Toast.makeText(this@MainActivity, outcome.message, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    onDeleteAudioTrack = { track, alsoDeleteFromDeviceStorage ->
                                        viewModel.deleteAudioTrack(track, alsoDeleteFromDeviceStorage) { outcome ->
                                            val pending = outcome.pendingSystemDeleteUris.mapNotNull {
                                                runCatching { Uri.parse(it) }.getOrNull()
                                            }
                                            if (pending.isNotEmpty()) {
                                                launchStorageMediaStoreDelete(pending)
                                            } else if (outcome.message.isNotBlank()) {
                                                Toast.makeText(this@MainActivity, outcome.message, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    onEnsurePackThumbnail = viewModel::ensurePackThumbnail,
                                    onOpenSettings = {
                                        pendingSettingsTarget = SettingsTarget.NONE
                                        navController.navigate("settings") { launchSingleTop = true }
                                    },
                                    onOpenColabAuthSettings = {
                                        pendingSettingsTarget = SettingsTarget.COLAB_AUTH
                                        navController.navigate("settings") { launchSingleTop = true }
                                    },
                                    onOpenDebugLogs = { showDebugLogsDialog = true },
                                    onDownloadLogsTxt = { handleDownloadLogsTxt(); Unit },
                                    onDismissLastCrash = viewModel::clearLastCrash,
                                    onDismissQuickTips = viewModel::dismissQuickTips,
                                    onRemoveQueuedJob = viewModel::removeQueuedJob,
                                    onSwitchToQueuedOffer = { queueId ->
                                        if (viewModel.switchToQueuedOffer(this@MainActivity, queueId)) {
                                            navigateToPlayer()
                                        }
                                    },
                                    onCancelQueuedOffer = { queueId ->
                                        viewModel.cancelQueuedOffer(this@MainActivity, queueId)
                                    },
                                    onTranslateTabVisible = {},
                                    audioTracks = audioTracks,
                                    recentAudioTracks = recentAudioTracks,
                                    podcastResumeStates = podcastResumeStates,
                                    podcastPositionsMs = podcastPositionsMs,
                                    musicState = musicState,
                                    liveMusicPositionMsFlow = viewModel.musicPositionMs,
                                    trackLyricsStates = trackLyricsStates,
                                    audioScanStatus = audioScanStatus,
                                    openAudioTabSignal = openAudioTabSignal,
                                    onPlayAudioTrack = { track, queue ->
                                        SubcolabApp.rearmFloatingMusicBar()
                                        viewModel.playAudioTrack(track, queue)
                                    },
                                    onPlayAllAudioTracks = { tracks ->
                                        SubcolabApp.rearmFloatingMusicBar()
                                        viewModel.playAllAudioTracks(tracks)
                                    },
                                    onPlayNextAudio = viewModel::playNextAudio,
                                    onAddAudioToQueue = viewModel::addAudioToQueue,
                                    onJumpToQueueIndex = viewModel::jumpToQueueIndex,
                                    onMoveQueueItem = viewModel::moveQueueItem,
                                    onRemoveQueueItem = viewModel::removeQueueItem,
                                    onToggleMusicPlayPause = viewModel::toggleMusicPlayPause,
                                    onSeekMusic = viewModel::seekMusic,
                                    onSeekMusicBy = viewModel::seekMusicBy,
                                    onNextMusic = viewModel::nextMusic,
                                    onPrevMusic = viewModel::prevMusic,
                                    onToggleMusicShuffle = viewModel::toggleMusicShuffle,
                                    onCycleMusicRepeat = viewModel::cycleMusicRepeat,
                                    onSetMusicSpeed = viewModel::setMusicSpeed,
                                    onSetPodcastPlaybackSpeed = viewModel::setPodcastPlaybackSpeed,
                                    onSetTranscriptFontFamily = viewModel::setTranscriptFontFamily,
                                    onSetTranscriptTextSizeSp = viewModel::setTranscriptTextSizeSp,
                                    onExportTranscriptTxt = { fileName, content ->
                                        val saved = viewModel.exportTranscriptAsTxt(fileName, content)
                                        if (saved != null) {
                                            Toast.makeText(
                                                this@MainActivity,
                                                "Saved to ${saved.displayPath}",
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        } else {
                                            pendingTranscriptExportContent = content
                                            exportTranscriptLauncher.launch(fileName)
                                        }
                                    },
                                    onStopMusic = viewModel::stopMusic,
                                    onCreatePlaylist = viewModel::createPlaylist,
                                    onRenamePlaylist = viewModel::renamePlaylist,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onAddTrackToPlaylist = viewModel::addTrackToPlaylist,
                                    onAddTracksToPlaylist = viewModel::addTracksToPlaylist,
                                    onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist,
                                    onDownloadVideoForAudioTrack = viewModel::downloadVideoForAudioTrack,
                                    onResolveLyricsQuery = viewModel::resolveLyricsQuery,
                                    onLoadTrackLyricsState = viewModel::loadTrackLyricsState,
                                    onSearchLyricsOnline = viewModel::searchLyricsOnline,
                                    onSetActiveLyricsVariant = viewModel::setActiveLyricsVariant,
                                    onGenerateWhisperLyrics = viewModel::generateWhisperLyrics,
                                    onGeneratePodcastTurboTranscript = viewModel::generatePodcastTurboTranscript,
                                    onStopWhisperLyrics = viewModel::stopWhisperLyrics,
                                    onDeleteTrackLyrics = viewModel::deleteTrackLyrics,
                                    onAddTranslationAndTranslitToLyrics = viewModel::addTranslationAndTransliterationToLyrics,
                                    onRescanAudioLibrary = viewModel::rescanAudioLibrary,
                                    onAudioTabSelectedChange = { selected ->
                                        isAudioTabSelectedInHome = selected
                                    },
                                    libraryPrefs = libraryPrefs,
                                    onDismissBannerEvent = viewModel::dismissBannerEvent,
                                    onImportLocalOrSharedAudioUri = { uri ->
                                        SubcolabApp.rearmFloatingMusicBar()
                                        viewModel.importLocalOrSharedAudioUri(uri)
                                    },
                                    onMoveTrackToPodcasts = viewModel::moveTrackToPodcasts,
                                    onRemoveTrackFromPodcasts = viewModel::removeTrackFromPodcasts,
                                    onRemoveTrackFromRecent = viewModel::removeTrackFromRecent,
                                    onMarkPodcastAsPlayed = viewModel::markPodcastAsPlayed,
                                    onResetPodcastProgress = viewModel::resetPodcastProgress,
                                    onHideAudioTrack = viewModel::hideAudioTrack,
                                    onEditAudioTrackMetadata = viewModel::editAudioTrackMetadata,
                                    customModels = customModels,
                                    isVaultUnlocked = isVaultUnlocked,
                                    highlightedVideoPackId = highlightedVideoPackId,
                                    openVideosTabSignal = openVideosTabSignal,
                                    hasCustomVaultPin = viewModel::hasCustomVaultPin,
                                    onUnlockVaultWithPin = viewModel::unlockVaultWithPin,
                                    onSetupVaultPinAndUnlock = viewModel::setupVaultPinAndUnlock,
                                    onLockVault = viewModel::lockVault,
                                    onImportLocalVideoToLibrary = { uri, onDone ->
                                        viewModel.importLocalVideoToLibrary(uri, onDone)
                                    },
                                    onExtractAudioFromVideoPack = { packId, onDone ->
                                        viewModel.extractAudioFromVideoPack(packId, onDone)
                                    },
                                    onHideVideoPackToVault = { packId, onDone ->
                                        viewModel.hideVideoPackToVault(packId) { res ->
                                            res.onSuccess { outcome ->
                                                val del = outcome.deleteResult
                                                if (del is VaultOriginalDeleteResult.NeedsSystemDeletePermission) {
                                                    launchVaultMediaStoreDelete(del.mediaStoreUris)
                                                }
                                            }
                                            onDone(res)
                                        }
                                    },
                                    onUnhideVideoPackFromVault = { packId, onDone ->
                                        viewModel.unhideVideoPackFromVault(packId, onDone)
                                    },
                                    batchSubtitleState = batchSubtitleState,
                                    preselectVideoPackIds = preselectVideoPackIdsSignal,
                                    onConsumePreselectVideoPackIds = { preselectVideoPackIdsSignal = emptyList() },
                                    promptInAppPickerName = promptInAppPickerNameSignal,
                                    onConsumePromptInAppPicker = { promptInAppPickerNameSignal = null },
                                    onRequestVideoPermission = { requestVideoPermissionIfNeeded() },
                                    onImportMultipleLocalVideosToLibrary = { uris, onDone ->
                                        viewModel.importMultipleLocalVideosToLibrary(uris, onDone)
                                    },
                                    onStartBatchSubtitles = viewModel::startBatchSubtitleJob,
                                    onRetryFailedBatchSubtitles = viewModel::retryFailedBatchSubtitles,
                                    onSkipCurrentBatchSubtitleItem = viewModel::skipCurrentBatchSubtitleItem,
                                    onCancelBatchSubtitles = viewModel::cancelBatchSubtitleJob,
                                    onDismissBatchSubtitleBanner = viewModel::dismissBatchSubtitleState,
                                    keepScreenAwake = keepScreenAwake,
                                    onToggleKeepScreenAwake = {
                                        viewModel.toggleKeepScreenAwake()
                                        val nowOn = viewModel.keepScreenAwake.value
                                        Toast.makeText(
                                            this@MainActivity,
                                            if (nowOn) "WakeLock ON — Screen will stay awake" else "WakeLock OFF — Normal screen timeout",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                    videoPodcastTracks = videoPodcastTracks,
                                    podcastFolders = podcastFolders,
                                    videoFolders = videoFolders,
                                    isLocalDownloadActive = jobLaneStatus.isLocalDownloadActive,
                                    isColabJobActive = jobLaneStatus.isColabJobActive,
                                    onCreatePodcastFolder = { name, initialKeys, parentFolderId ->
                                        viewModel.createPodcastFolder(name, initialKeys, parentFolderId)
                                    },
                                    onRenamePodcastFolder = { folderId, newName ->
                                        viewModel.renamePodcastFolder(folderId, newName)
                                    },
                                    onMovePodcastFolder = { folderId, targetParentId ->
                                        viewModel.movePodcastFolder(folderId, targetParentId)
                                    },
                                    onDeletePodcastFolder = { folderId ->
                                        viewModel.deletePodcastFolder(folderId)
                                    },
                                    onAddItemsToPodcastFolder = { folderId, itemKeys ->
                                        viewModel.addItemsToPodcastFolder(folderId, itemKeys)
                                    },
                                    onRemoveItemFromPodcastFolder = { folderId, itemKey ->
                                        viewModel.removeItemFromPodcastFolder(folderId, itemKey)
                                    },
                                    onSetItemPodcastFolders = { itemKey, folderIds ->
                                        viewModel.setItemPodcastFolders(itemKey, folderIds)
                                    },
                                    onCreateVideoFolder = { name, initialPackIds, parentFolderId ->
                                        viewModel.createVideoFolder(name, initialPackIds, parentFolderId)
                                    },
                                    onRenameVideoFolder = { folderId, newName ->
                                        viewModel.renameVideoFolder(folderId, newName)
                                    },
                                    onMoveVideoFolder = { folderId, targetParentId ->
                                        viewModel.moveVideoFolder(folderId, targetParentId)
                                    },
                                    onDeleteVideoFolder = { folderId ->
                                        viewModel.deleteVideoFolder(folderId)
                                    },
                                    onAddItemsToVideoFolder = { folderId, packIds ->
                                        viewModel.addItemsToVideoFolder(folderId, packIds)
                                    },
                                    onRemoveItemFromVideoFolder = { folderId, packId ->
                                        viewModel.removeItemFromVideoFolder(folderId, packId)
                                    },
                                    onSetItemVideoFolders = { packId, folderIds ->
                                        viewModel.setItemVideoFolders(packId, folderIds)
                                    },
                                    onPlayVideoPodcast = { packId ->
                                        if (viewModel.openSavedPackInPlayer(packId)) {
                                            viewModel.dismissReadyPrompt()
                                            SubcolabForegroundService.cancelReadyNotification(this@MainActivity)
                                            navigateToPlayer()
                                        } else if (viewModel.isPackMissingVideoPermission(packId)) {
                                            requestVideoPermissionIfNeeded()
                                        } else {
                                            val target = viewModel.jobState.value.savedPacks.firstOrNull { it.effectiveId == packId }
                                            if (target?.isLocalVideo == true) {
                                                promptInAppPickerNameSignal = target.displayName
                                            }
                                        }
                                    },
                                    onToggleVideoPackPodcast = { pack, isPodcast ->
                                        viewModel.setVideoPackPodcast(pack.effectiveId, isPodcast)
                                        val msg = if (isPodcast) {
                                            "Moved \"${pack.displayName}\" to Podcasts"
                                        } else {
                                            "Moved \"${pack.displayName}\" back to Videos"
                                        }
                                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                    },
                                    onOpenVideoInFfmpegEditor = { pack ->
                                        val uriStr = pack.mp4UriString?.takeIf { it.isNotBlank() }
                                            ?: pack.internalVideoPath?.takeIf { it.isNotBlank() }
                                            ?: pack.sourceUrl.takeIf { pack.isLocalVideo && it.isNotBlank() }
                                            .orEmpty()
                                        FFmpegEditorActivity.launch(
                                            context = this@MainActivity,
                                            uriString = uriStr,
                                            filePath = pack.internalVideoPath,
                                            displayName = pack.displayName,
                                            isVideo = true,
                                            durationMs = pack.durationMs,
                                        )
                                    },
                                    onOpenMultipleVideosInFfmpegEditor = { packs ->
                                        val clips = packs.mapNotNull { pack ->
                                            val uriStr = pack.mp4UriString?.takeIf { it.isNotBlank() }
                                                ?: pack.internalVideoPath?.takeIf { it.isNotBlank() }
                                                ?: pack.sourceUrl.takeIf { pack.isLocalVideo && it.isNotBlank() }
                                                ?: return@mapNotNull null
                                            ClipMediaInfo(
                                                uriString = uriStr,
                                                filePath = pack.internalVideoPath,
                                                displayName = pack.displayName,
                                                isVideo = true,
                                                durationMs = pack.durationMs,
                                            )
                                        }
                                        if (clips.isNotEmpty()) {
                                            FFmpegEditorActivity.launchMultiple(
                                                context = this@MainActivity,
                                                clips = clips,
                                                startInMergeMode = clips.size >= 2,
                                            )
                                        }
                                    },
                                    onOpenAudioInFfmpegEditor = { track ->
                                        FFmpegEditorActivity.launch(
                                            context = this@MainActivity,
                                            uriString = track.uriString,
                                            filePath = track.filePath,
                                            displayName = track.title,
                                            isVideo = track.isVideo,
                                            durationMs = track.durationMs,
                                        )
                                    },
                                    onOpenMultipleAudiosInFfmpegEditor = { tracks ->
                                        val hasVideo = tracks.any { it.isVideo }
                                        val hasAudio = tracks.any { !it.isVideo }
                                        if (hasVideo && hasAudio) {
                                            Toast.makeText(
                                                this@MainActivity,
                                                "Select either all videos or all audio tracks for FFmpeg Editor.",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else if (tracks.isNotEmpty()) {
                                            val clips = tracks.map { tr ->
                                                ClipMediaInfo(
                                                    uriString = tr.uriString,
                                                    filePath = tr.filePath,
                                                    displayName = tr.title,
                                                    isVideo = tr.isVideo,
                                                    durationMs = tr.durationMs,
                                                )
                                            }
                                            FFmpegEditorActivity.launchMultiple(
                                                context = this@MainActivity,
                                                clips = clips,
                                                startInMergeMode = clips.size >= 2,
                                            )
                                        }
                                    },
                                    onEnqueueBatchUrl = { url, mode, videoMaxHeight, audioQuality ->
                                        app.coordinator.startUrlJob(
                                            rawUrl = url,
                                            sourceLang = selectedLang,
                                            workflowMode = mode,
                                            fromExternalShare = false,
                                            reusePreviousCache = false,
                                            videoMaxHeight = videoMaxHeight,
                                            audioQualityOverride = audioQuality,
                                        )
                                    },
                                    ffmpegJobState = ffmpegJobState,
                                    openFfmpegTabSignal = openFfmpegTabSignal,
                                    onCancelFfmpegJob = { app.ffmpegJobManager.cancelCurrentJob() },
                                    onDismissFfmpegError = { app.ffmpegJobManager.dismissError() },
                                    onOpenFfmpegEditorFromTab = {
                                        val srcUri = ffmpegJobState.sourceUri
                                            ?: ffmpegJobState.sourceFilePath
                                        if (!srcUri.isNullOrBlank()) {
                                            FFmpegEditorActivity.launch(
                                                context = this@MainActivity,
                                                uriString = srcUri,
                                                filePath = ffmpegJobState.sourceFilePath,
                                                displayName = ffmpegJobState.sourceDisplayName ?: "Media",
                                                isVideo = ffmpegJobState.isVideo,
                                                durationMs = ffmpegJobState.sourceDurationMs,
                                            )
                                        } else {
                                            startActivity(Intent(this@MainActivity, FFmpegEditorActivity::class.java))
                                        }
                                    },
                                    onStartDirectVideoJobTo = { maxH, dest, folderId ->
                                        viewModel.startDirectVideoJob(
                                            maxHeight = maxH,
                                            targetDestination = dest,
                                            targetFolderId = folderId,
                                        )
                                    },
                                    onStartDirectAudioJobTo = { audioPref, dest, folderId ->
                                        viewModel.startDirectAudioJob(
                                            audioQualityOverride = audioPref,
                                            targetDestination = dest,
                                            targetFolderId = folderId,
                                        )
                                    },
                                    onMoveTrackToDestination = viewModel::moveTrackToDestination,
                                    onMoveVideoPackToDestination = viewModel::moveVideoPackToDestination,
                                    onSetAudioDownloadDestination = viewModel::setAudioDownloadDestination,
                                    onSetVideoDownloadDestination = viewModel::setVideoDownloadDestination,
                                    onUpdateColdLaunchState = viewModel::updateColdLaunchState,
                                    onRestoreLastPlayingMediaIfIdle = viewModel::restoreLastPlayingMediaIfIdle,
                                    onRegisterScrollSnapshotProvider = { provider ->
                                        scrollSnapshotProvider = provider
                                    },
                                    onImportLocalVideosIntoFolder = { uris, targetFolderId ->
                                        viewModel.importLocalVideosIntoFolder(uris, targetFolderId) { added, dups, failed ->
                                            val msg = when {
                                                added > 0 && dups > 0 -> "Added $added video(s) ($dups already in library)"
                                                added > 0 -> "Added $added video(s)"
                                                dups > 0 -> "Already in library"
                                                failed > 0 -> "Could not add selected video(s)"
                                                else -> null
                                            }
                                            if (msg != null) {
                                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    onImportPodcastUrisIntoFolder = { uris, targetFolderId ->
                                        viewModel.importPodcastUrisIntoFolder(uris, targetFolderId) { added, dups, failed ->
                                            val msg = when {
                                                added > 0 && dups > 0 -> "Added $added podcast(s) ($dups already in library)"
                                                added > 0 -> "Added $added podcast(s)"
                                                dups > 0 -> "Already in library"
                                                failed > 0 -> "Could not add selected file(s)"
                                                else -> null
                                            }
                                            if (msg != null) {
                                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    onImportMultipleAudioUris = { uris ->
                                        viewModel.importMultipleAudioUris(uris) { added, dups, failed ->
                                            val msg = when {
                                                added > 0 && dups > 0 -> "Added $added track(s) ($dups already in library)"
                                                added > 0 -> "Added $added track(s)"
                                                dups > 0 -> "Already in library"
                                                failed > 0 -> "Could not add selected audio"
                                                else -> null
                                            }
                                            if (msg != null) {
                                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    onImportAudiobooks = viewModel::importAudiobooks,
                                    onPlayAudiobook = viewModel::playAudiobook,
                                    onSetAudiobookSpeed = viewModel::setAudiobookPlaybackSpeed,
                                    onSetAudiobookSleepTimer = viewModel::setAudiobookSleepTimer,
                                    onSetAudiobookVolumeBoost = viewModel::setAudiobookVolumeBoost,
                                    onUndoAudiobookJump = viewModel::undoAudiobookJump,
                                    onUpdateAudiobookSettings = viewModel::updateAudiobookSettings,
                                    onReorderAudiobookChapters = viewModel::reorderAudiobookChapters,
                                    onRemoveAudiobookChapter = viewModel::removeAudiobookChapter,
                                    onMarkAudiobookCompleted = viewModel::markAudiobookCompleted,
                                    onResetAudiobookProgress = viewModel::resetAudiobookProgress,
                                    onMoveAudiobookToDestination = viewModel::moveAudiobookToDestination,
                                    onDeleteAudiobook = viewModel::deleteAudiobook,
                                    onBackfillAudiobookMetadata = viewModel::backfillMissingAudiobookMetadata,
                                    audiobookSyncJobState = audiobookSyncState,
                                    onAttachAudiobookEbook = viewModel::attachAudiobookEbook,
                                    onRemoveAudiobookEbook = viewModel::removeAudiobookEbook,
                                    onUpdateAudiobookEntry = viewModel::updateAudiobookEntry,
                                    onStartAudiobookSync = { bookId, startMs, durMs, mode ->
                                        viewModel.startAudiobookSync(bookId, startMs, durMs, mode)
                                    },
                                    onCancelAudiobookSync = viewModel::cancelAudiobookSync,
                                )
                            }

                            composable("player") {
                                PlayerScreen(
                                    jobState = playerJobState,
                                    liveSrtRevision = playerSrtRevision,
                                    readyQueuedOffers = jobState.readyQueuedOffers,
                                    subtitleFontSize = settings.subtitleFontSize,
                                    subtitleDelaySec = settings.subtitleDelaySec,
                                    subtitleBorderSize = settings.subtitleBorderSize,
                                    subtitleBoxEnabled = settings.subtitleBoxEnabled,
                                    playerSeekStepSec = settings.playerSeekStepSec,
                                    isInPictureInPicture = isInPipMode,
                                    onEnterPip = { enterPipIfSupported() },
                                    onOpenDebugLogs = { showDebugLogsDialog = true },
                                    onPlayerVisibilityChange = viewModel::setPlayerScreenOpen,
                                    onUpdateSubtitleDelay = viewModel::setSubtitleDelaySec,
                                    onUpdateSubtitleFontSize = viewModel::setSubtitleFontSize,
                                    onUpdateSubtitleStyle = { border, box ->
                                        viewModel.setSubtitleBorderSize(border)
                                        viewModel.setSubtitleBoxEnabled(box)
                                    },
                                    onRetryStream = viewModel::retryPlayback,
                                    onSwitchToQueuedOffer = { queueId ->
                                        viewModel.switchToQueuedOffer(this@MainActivity, queueId)
                                    },
                                    onCancelQueuedOffer = { queueId ->
                                        viewModel.cancelQueuedOffer(this@MainActivity, queueId)
                                    },
                                    globalKeepScreenAwake = keepScreenAwake,
                                    initialSeekPositionMs = viewModel.getVideoPodcastResumePositionMs(playerJobState.activePackId),
                                    onSaveResumePosition = { posMs, durMs ->
                                        playerJobState.activePackId?.let { packId ->
                                            viewModel.saveVideoPodcastResume(packId, posMs, durMs)
                                        }
                                    },
                                    onBack = {
                                        navController.popBackStack()
                                    },
                                )
                            }

                            composable("settings") {
                                SettingsScreen(
                                    initialTarget = pendingSettingsTarget,
                                    onConsumeTarget = { pendingSettingsTarget = SettingsTarget.NONE },
                                    authState = authState,
                                    settings = settings,
                                    audioScanStatus = audioScanStatus,
                                    geminiRegistry = geminiRegistry,
                                    lastCrashText = lastCrashText,
                                    hiddenAudioCount = libraryPrefs.hiddenAudioKeys.size,
                                    onSignInLoopback = { viewModel.signInWithLoopback(this@MainActivity) },
                                    onLaunchCopyPasteAuth = { viewModel.launchCopyPasteAuth(this@MainActivity) },
                                    onCompleteCopyPasteAuth = viewModel::completeCopyPasteAuth,
                                    onDismissCopyPasteAuth = viewModel::dismissCopyPasteAuth,
                                    onSignOut = viewModel::signOut,
                                    onImportCookies = viewModel::importCookies,
                                    onClearCookies = viewModel::clearCookies,
                                    onSetCleanAudio = viewModel::setCleanAudio,
                                    onSetUseCustomTunnel = viewModel::setUseCustomTunnel,
                                    onSetCustomTunnelConfig = viewModel::setCustomTunnelConfig,
                                    onSetCustomOauthConfig = viewModel::setCustomOauthConfig,
                                    onSetSubtitleFontSize = viewModel::setSubtitleFontSize,
                                    onSetModelId = viewModel::setModelId,
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onSetAudioQualityPreference = viewModel::setAudioQualityPreference,
                                    onSetFloatingBarOpacity = viewModel::setFloatingBarOpacity,
                                    onSaveGeminiApiKey = viewModel::saveGeminiApiKey,
                                    onClearGeminiApiKey = viewModel::clearGeminiApiKey,
                                    onRefreshGeminiModelsNow = viewModel::refreshGeminiModelsNow,
                                    onSetProcessingEngine = viewModel::setProcessingEngine,
                                    onSetSubtitleQualityMode = viewModel::setSubtitleQualityMode,
                                    onSetPreferColabOver10Min = viewModel::setPreferColabOver10Min,
                                    onSetPreferColabThresholdMin = viewModel::setPreferColabThresholdMin,
                                    onSetRaceWhenColabWarm = viewModel::setRaceWhenColabWarm,
                                    onAddAudioFolder = viewModel::addCustomAudioFolder,
                                    onRemoveAudioFolder = viewModel::removeCustomAudioFolder,
                                    onRescanAudioLibrary = viewModel::rescanAudioLibrary,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onRestoreHiddenAudioTracks = { viewModel.restoreHiddenAudioTracks() },
                                    onExportLayoutBackupToUri = viewModel::exportLibraryLayoutBackupToUri,
                                    onImportLayoutBackupFromUri = viewModel::importLibraryLayoutBackupFromUri,
                                    onRestoreQuickTipsAndBanners = viewModel::restoreQuickTipsAndBanners,
                                    onOpenDebugLogs = { showDebugLogsDialog = true },
                                    onDownloadLogsTxt = { handleDownloadLogsTxt(); Unit },
                                    customModels = customModels,
                                    isVaultUnlocked = isVaultUnlocked,
                                    hasCustomVaultPin = viewModel::hasCustomVaultPin,
                                    onUnlockVaultWithPin = viewModel::unlockVaultWithPin,
                                    onSetupVaultPinAndUnlock = viewModel::setupVaultPinAndUnlock,
                                    onChangeVaultPin = viewModel::changeVaultPin,
                                    onLockVault = viewModel::lockVault,
                                    onSetTranscribeModel = viewModel::setTranscribeModel,
                                    onSetTranslateModel = viewModel::setTranslateModel,
                                    onSetAllowCloudFallbackForLocalModels = viewModel::setAllowCloudFallbackForLocalModels,
                                    onSetStrictUncensoredLocal = viewModel::setStrictUncensoredLocal,
                                    onResolveHuggingFaceModel = viewModel::resolveHuggingFaceModel,
                                    onSaveCustomModelRecipe = viewModel::saveCustomModelRecipe,
                                    onDeleteCustomModelRecipe = viewModel::deleteCustomModelRecipe,
                                    onClearAllCustomModels = viewModel::clearAllCustomModels,
                                    onClearCachedColabModels = viewModel::clearCachedColabModels,
                                    onCheckAndUpdateModels = viewModel::checkAndUpdateAllModels,
                                    onBack = {
                                        navController.popBackStack()
                                    },
                                )
                            }
                        }

                        // In-app Ready to Watch prompt (Watch Now / Later) when user remained in SUBCOLAB
                        if (jobState.isReadyPromptVisible &&
                            hasPlayableMedia &&
                            navRoute != "player"
                        ) {
                            val isStreamingLive = jobState.isLiveStreaming || (jobState.playableChunks.isNotEmpty() && jobState.playableVideoSource == null)
                            AlertDialog(
                                onDismissRequest = {
                                    viewModel.dismissReadyPrompt()
                                    SubcolabForegroundService.cancelReadyNotification(this@MainActivity)
                                },
                                containerColor = SubcolabColors.SurfaceDark,
                                titleContentColor = SubcolabColors.TextPrimary,
                                textContentColor = SubcolabColors.TextSecondary,
                                title = {
                                    Text(
                                        text = if (jobState.isLiveStreaming) "Live Stream Ready" else if (isStreamingLive) "Ready to Watch" else "Download Ready",
                                        fontWeight = FontWeight.Bold,
                                    )
                                },
                                text = {
                                    Text(
                                        text = if (jobState.isLiveStreaming) {
                                            "${jobState.titleSlug.replace('_', ' ')}\n\n" +
                                                "${jobState.cueCount} English cues ready. Remaining subtitles will stream live in the background."
                                        } else if (isStreamingLive) {
                                            "${jobState.titleSlug.replace('_', ' ')}\n\n" +
                                                "${jobState.cueCount} English cues ready. Remaining chunks & subtitles will continue in the background."
                                        } else {
                                            "${jobState.titleSlug.replace('_', ' ')}\n\n" +
                                                "${jobState.cueCount} English subtitle cues ready. Saved to Downloads/SUBCOLAB/."
                                        },
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            viewModel.onPlayerOpened(this@MainActivity)
                                            navigateToPlayer()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SubcolabColors.SagePrimary,
                                            contentColor = Color.White,
                                        ),
                                    ) {
                                        Text("Watch Now", fontWeight = FontWeight.Bold)
                                    }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            viewModel.dismissReadyPrompt()
                                            SubcolabForegroundService.cancelReadyNotification(this@MainActivity)
                                        },
                                    ) {
                                        Text("Later", color = SubcolabColors.TextPrimary)
                                    }
                                },
                            )
                        }

                        if (showDebugLogsDialog) {
                            DebugLogsDialog(
                                lastCrashText = lastCrashText,
                                debugLogs = debugLogs,
                                onDownloadLogsTxt = handleDownloadLogsTxt,
                                onClearLastCrash = viewModel::clearLastCrash,
                                onClearLogs = viewModel::clearDebugLogs,
                                onDismiss = { showDebugLogsDialog = false },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        val app = application as? SubcolabApp ?: return
        val scrollSnaps = scrollSnapshotProvider?.invoke().orEmpty()
        runCatching { app.musicController.syncPositionImmediately() }
        val musicSt = app.musicController.state.value
        val curTrack = musicSt.currentTrack
        val livePos = musicSt.positionMs
        app.privateStateStore.updateColdLaunchState { cur ->
            val nextScrolls = if (scrollSnaps.isNotEmpty()) cur.scrollPositions + scrollSnaps else cur.scrollPositions
            if (curTrack != null) {
                cur.copy(
                    scrollPositions = nextScrolls,
                    lastMediaItemKey = curTrack.id,
                    lastMediaType = if (curTrack.isVideo) "video" else "audio",
                    lastMediaPositionMs = livePos.coerceAtLeast(0L),
                    lastMediaDurationMs = maxOf(musicSt.durationMs, curTrack.durationMs).coerceAtLeast(0L),
                    lastMediaTitle = curTrack.title,
                )
            } else {
                cur.copy(scrollPositions = nextScrolls)
            }
        }
        runCatching { app.privateStateStore.flushLibraryPrefsBlocking() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (currentRoute == "player") {
            enterPipIfSupported()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private fun enterPipIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    private fun handleIncomingIntent(intent: Intent?, allowPermissionLaunch: Boolean = true) {
        if (intent == null) return
        val switchQueueId = intent.getStringExtra(EXTRA_SWITCH_QUEUE_ID)
        if (!switchQueueId.isNullOrBlank()) {
            switchQueueIdSignal = switchQueueId
        } else if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) {
            openPlayerSignal = true
        } else if (intent.getBooleanExtra(EXTRA_OPEN_AUDIO, false)) {
            openAudioTabSignal++
        } else if (intent.getBooleanExtra(EXTRA_OPEN_VIDEOS, false)) {
            intent.getStringExtra(EXTRA_HIGHLIGHT_PACK_ID)?.takeIf { it.isNotBlank() }?.let {
                viewModel.highlightVideoPack(it)
            }
            intent.getStringArrayListExtra(EXTRA_PRESELECT_PACK_IDS)?.takeIf { it.isNotEmpty() }?.let { ids ->
                preselectVideoPackIdsSignal = ids.toList()
            }
            intent.getStringExtra(EXTRA_PROMPT_IN_APP_PICKER_NAME)?.takeIf { it.isNotBlank() }?.let { name ->
                promptInAppPickerNameSignal = name
            }
            if (allowPermissionLaunch && intent.getBooleanExtra(EXTRA_REQUEST_VIDEO_PERMISSION, false)) {
                requestVideoPermissionIfNeeded()
            }
            openVideosTabSignal++
        } else if (intent.getBooleanExtra(EXTRA_OPEN_FFMPEG_TAB, false)) {
            openFfmpegTabSignal++
        }
    }

    private fun requestStartupPermissionsIfNeeded(includeVideo: Boolean = true) {
        val missing = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                missing += Manifest.permission.POST_NOTIFICATIONS
            }
            if (includeVideo &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                missing += Manifest.permission.READ_MEDIA_VIDEO
            }
        } else if (includeVideo) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                missing += Manifest.permission.READ_EXTERNAL_STORAGE
            }
        }
        if (missing.isNotEmpty()) {
            startupPermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requestVideoPermissionIfNeeded() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            videoPermissionLauncher.launch(perm)
        } else {
            viewModel.refreshLocalMediaPacksAfterPermissionGrant()
        }
    }

    private fun requestAudioPermissionIfNeeded() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            audioPermissionLauncher.launch(perm)
        }
    }
}

@Composable
private fun StartupLoadingScreen() {
    val infiniteTransition = rememberInfiniteTransition(label = "startup_pulse")
    val ringScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring_scale",
    )
    val ringAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring_alpha",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SubcolabColors.Obsidian),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier.size(116.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .size(104.dp)
                        .scale(ringScale)
                        .alpha(ringAlpha),
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(2.dp, SubcolabColors.SagePrimary),
                ) {}

                CircularProgressIndicator(
                    modifier = Modifier.size(92.dp),
                    color = SubcolabColors.SagePrimary,
                    trackColor = SubcolabColors.SurfaceElevated,
                    strokeWidth = 3.5.dp,
                )

                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(SubcolabColors.CardSurface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.ClosedCaption,
                        contentDescription = "SUBCOLAB",
                        tint = SubcolabColors.DangerRed,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "SUBCOLAB",
                color = SubcolabColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Starting SUBCOLAB...",
                color = SubcolabColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
