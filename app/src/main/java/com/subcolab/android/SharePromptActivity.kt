package com.subcolab.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.subcolab.android.media.InspectedMediaFormats
import com.subcolab.android.media.LocalAudioExtractor
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.ColabModelRecipe
import com.subcolab.android.model.DownloadDestinationRouter
import com.subcolab.android.model.MediaClipDraftState
import com.subcolab.android.model.MediaClipSection
import com.subcolab.android.model.MediaDownloadDestination
import com.subcolab.android.model.MediaFolderTree
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.model.SubtitleRetranslateOptions
import com.subcolab.android.model.VideoFormatOption
import com.subcolab.android.model.VideoFormatTier
import com.subcolab.android.model.WhisperLanguages
import com.subcolab.android.model.WhisperModels
import com.subcolab.android.model.WorkflowMode
import com.subcolab.android.service.LocalVideoImportResult
import com.subcolab.android.service.SubcolabCoordinator
import com.subcolab.android.ui.components.ClipSectionSelector
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.ui.theme.SubcolabTheme
import com.subcolab.android.util.UrlUnwrapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single-frame 2-tab dialog shown over Dailymotion, Bilibili, browsers, or YouTube when sharing a link,
 * or when opening/sharing a local video or audio file via ACTION_SEND / ACTION_VIEW.
 */
class SharePromptActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)

        val sharedMediaUris = extractSharedMediaUris(intent)
        val rawInput = if (sharedMediaUris.isEmpty()) extractSharedText(intent) else ""
        val cleanUrl = if (sharedMediaUris.isEmpty()) UrlUnwrapper.extractAndUnwrap(rawInput) else ""
        val hasValidUrl = sharedMediaUris.isEmpty() && UrlUnwrapper.isValidVideoUrl(cleanUrl)

        if (sharedMediaUris.isEmpty() && !hasValidUrl) {
            finish()
            return
        }

        sharedMediaUris.forEach { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }

        val app = application as SubcolabApp

        setContent {
            val settings by app.settingsRepository.settings.collectAsState()
            val initialLang = app.coordinator.state.value.sourceLang
                .takeIf { it.isNotBlank() && it != "auto" }
                ?: settings.defaultSourceLang.ifBlank { "auto" }

            SubcolabTheme(themeMode = settings.themeMode) {
                val customModels by app.privateStateStore.customModels.collectAsState()
                if (sharedMediaUris.size == 1) {
                    val sharedMediaUri = sharedMediaUris.first()
                    var statusLabel by remember { mutableStateOf("Inspecting media file...") }

                    LaunchedEffect(sharedMediaUri) {
                        val probe = withContext(Dispatchers.IO) {
                            LocalAudioExtractor.inspectLocalMediaUri(this@SharePromptActivity, sharedMediaUri)
                        }
                        if (!probe.hasVideo && probe.hasAudio) {
                            statusLabel = "Adding audio to SUBCOLAB library..."
                            val imported = withContext(Dispatchers.IO) {
                                app.coordinator.importSharedOrLocalAudioTrack(sharedMediaUri)
                            }
                            if (imported != null) {
                                SubcolabApp.rearmFloatingMusicBar()
                                app.musicController.playTrack(imported, listOf(imported))
                                startActivity(MainActivity.createOpenAudioIntent(this@SharePromptActivity))
                                finish()
                            } else {
                                Toast.makeText(
                                    this@SharePromptActivity,
                                    "Could not import shared audio file",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                finish()
                            }
                        } else {
                            statusLabel = "Adding video to SUBCOLAB Videos tab..."
                            val importResult = withContext(Dispatchers.IO) {
                                app.coordinator.importLocalVideoToLibraryWithResult(sharedMediaUri)
                            }
                            when (importResult) {
                                is LocalVideoImportResult.Imported -> {
                                    Toast.makeText(
                                        this@SharePromptActivity,
                                        "Added to Videos: ${importResult.pack.displayName}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    startActivity(
                                        MainActivity.createOpenVideosIntent(
                                            context = this@SharePromptActivity,
                                            highlightPackId = importResult.pack.effectiveId,
                                            requestVideoPermission = importResult.needsVideoPermission,
                                        ),
                                    )
                                    finish()
                                }
                                is LocalVideoImportResult.NeedsInAppPicker -> {
                                    startActivity(
                                        MainActivity.createOpenVideosIntent(
                                            context = this@SharePromptActivity,
                                            requestVideoPermission = !SubcolabCoordinator.hasVideoStoragePermission(this@SharePromptActivity),
                                            promptInAppPickerName = importResult.displayName,
                                        ),
                                    )
                                    finish()
                                }
                                is LocalVideoImportResult.Failed -> {
                                    Toast.makeText(
                                        this@SharePromptActivity,
                                        importResult.reason,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    finish()
                                }
                            }
                        }
                    }

                    LocalMediaProbingCard(
                        label = statusLabel,
                        onCancel = { finish() },
                    )
                } else if (sharedMediaUris.size > 1) {
                    var statusLabel by remember { mutableStateOf("Importing ${sharedMediaUris.size} shared files...") }

                    LaunchedEffect(sharedMediaUris) {
                        val result = withContext(Dispatchers.IO) {
                            val audioUris = mutableListOf<Uri>()
                            val videoUris = mutableListOf<Uri>()
                            for (uri in sharedMediaUris) {
                                val probe = LocalAudioExtractor.inspectLocalMediaUri(this@SharePromptActivity, uri)
                                if (!probe.hasVideo && probe.hasAudio) {
                                    audioUris.add(uri)
                                } else {
                                    videoUris.add(uri)
                                }
                            }
                            val importedAudio = audioUris.mapNotNull { app.coordinator.importSharedOrLocalAudioTrack(it) }
                            val importedVideos = mutableListOf<com.subcolab.android.model.SavedPack>()
                            var needsVideoPerm = false
                            var firstPickerName: String? = null
                            for (vUri in videoUris) {
                                when (val res = app.coordinator.importLocalVideoToLibraryWithResult(vUri)) {
                                    is LocalVideoImportResult.Imported -> {
                                        importedVideos += res.pack
                                        if (res.needsVideoPermission) needsVideoPerm = true
                                    }
                                    is LocalVideoImportResult.NeedsInAppPicker -> {
                                        if (firstPickerName == null) firstPickerName = res.displayName
                                    }
                                    is LocalVideoImportResult.Failed -> Unit
                                }
                            }
                            Triple(importedAudio, importedVideos.toList(), needsVideoPerm to firstPickerName)
                        }
                        val (importedAudio, importedVideos, videoRecovery) = result
                        val (needsVideoPerm, firstPickerName) = videoRecovery
                        if (importedVideos.isNotEmpty()) {
                            Toast.makeText(
                                this@SharePromptActivity,
                                "Added ${importedVideos.size} videos — ready for batch subtitles",
                                Toast.LENGTH_SHORT,
                            ).show()
                            startActivity(
                                MainActivity.createOpenVideosIntent(
                                    context = this@SharePromptActivity,
                                    highlightPackId = importedVideos.first().effectiveId,
                                    preselectPackIds = importedVideos.map { it.effectiveId },
                                    requestVideoPermission = needsVideoPerm,
                                    promptInAppPickerName = firstPickerName,
                                ),
                            )
                            finish()
                        } else if (firstPickerName != null) {
                            startActivity(
                                MainActivity.createOpenVideosIntent(
                                    context = this@SharePromptActivity,
                                    requestVideoPermission = !SubcolabCoordinator.hasVideoStoragePermission(this@SharePromptActivity),
                                    promptInAppPickerName = firstPickerName,
                                ),
                            )
                            finish()
                        } else if (importedAudio.isNotEmpty()) {
                            SubcolabApp.rearmFloatingMusicBar()
                            app.musicController.playTrack(importedAudio.first(), importedAudio)
                            startActivity(MainActivity.createOpenAudioIntent(this@SharePromptActivity))
                            finish()
                        } else {
                            Toast.makeText(
                                this@SharePromptActivity,
                                "Could not import shared media files",
                                Toast.LENGTH_SHORT,
                            ).show()
                            finish()
                        }
                    }

                    LocalMediaProbingCard(
                        label = statusLabel,
                        onCancel = { finish() },
                    )
                } else {
                    var showWatchNowNotice by remember { mutableStateOf(false) }
                    var queuedNoticePosition by remember { mutableStateOf<Int?>(null) }

                    val qPos = queuedNoticePosition
                    if (qPos != null) {
                        LaunchedEffect(qPos) {
                            delay(2_200L)
                            finish()
                        }
                        QueuedJobNotice(
                            queuePosition = qPos,
                            onDismiss = { finish() },
                        )
                    } else if (showWatchNowNotice) {
                        LaunchedEffect(Unit) {
                            delay(2_000L)
                            finish()
                        }
                        WatchNowStartedNotice(onDismiss = { finish() })
                    } else {
                        val libraryPrefs by app.privateStateStore.libraryPrefs.collectAsState()
                        ShareOverlayCard(
                            sharedUrl = cleanUrl,
                            initialLang = initialLang,
                            defaultCleanAudio = settings.cleanAudio,
                            defaultVocalBoost = settings.defaultVocalBoost,
                            defaultHighPrecisionBeam = settings.defaultHighPrecisionBeam,
                            defaultIncludeOriginalSubs = settings.defaultIncludeOriginalSubs,
                            defaultModelId = WhisperModels.normalize(settings.modelId),
                            defaultTranscribeModelId = settings.transcribeModelId,
                            defaultTranslateModelId = settings.translateModelId,
                            customModels = customModels,
                            whisperJavUnlocked = settings.whisperJavUnlocked,
                            whisperJavVersion = settings.whisperJavVersion,
                            defaultQualityMode = settings.subtitleQualityMode,
                            defaultAudioQuality = settings.audioQualityPreference,
                            videoFolders = libraryPrefs.videoFolders,
                            podcastFolders = libraryPrefs.podcastFolders,
                            initialVideoDest = DownloadDestinationRouter.resolveVideoDestination(libraryPrefs.lastVideoDownloadDest),
                            initialVideoFolderId = DownloadDestinationRouter.resolveValidFolderId(
                                destination = DownloadDestinationRouter.resolveVideoDestination(libraryPrefs.lastVideoDownloadDest),
                                folderId = libraryPrefs.lastVideoDownloadFolderId,
                                videoFolders = libraryPrefs.videoFolders,
                                podcastFolders = libraryPrefs.podcastFolders,
                            ),
                            initialAudioDest = DownloadDestinationRouter.resolveAudioDestination(libraryPrefs.lastAudioDownloadDest),
                            initialAudioFolderId = DownloadDestinationRouter.resolveValidFolderId(
                                destination = DownloadDestinationRouter.resolveAudioDestination(libraryPrefs.lastAudioDownloadDest),
                                folderId = libraryPrefs.lastAudioDownloadFolderId,
                                videoFolders = libraryPrefs.videoFolders,
                                podcastFolders = libraryPrefs.podcastFolders,
                            ),
                            onSetVideoDest = { dest, folderId ->
                                app.privateStateStore.setVideoDownloadDestination(dest, folderId)
                            },
                            onSetAudioDest = { dest, folderId ->
                                app.privateStateStore.setAudioDownloadDestination(dest, folderId)
                            },
                            onInspectFormats = { app.coordinator.inspectFormatsForUrl(cleanUrl) },
                            onCancel = { finish() },
                            onStartSaveMedia = { workflowMode, videoMaxHeight, clipSection, audioQualityOverride, targetDest, targetFolderId ->
                                val queuePos = app.coordinator.startUrlJob(
                                    rawUrl = cleanUrl,
                                    sourceLang = initialLang,
                                    workflowMode = workflowMode,
                                    fromExternalShare = true,
                                    reusePreviousCache = false,
                                    videoMaxHeight = videoMaxHeight,
                                    audioQualityOverride = audioQualityOverride,
                                    clipSection = clipSection,
                                    targetDestination = targetDest,
                                    targetFolderId = targetFolderId,
                                )
                                if (queuePos > 0) queuedNoticePosition = queuePos else finish()
                            },
                            onStart = { selectedOptions, workflowMode, videoMaxHeight, clipSection, audioQualityOverride ->
                                val queuePos = app.coordinator.startUrlJob(
                                    rawUrl = cleanUrl,
                                    sourceLang = selectedOptions.sourceLang,
                                    workflowMode = workflowMode,
                                    fromExternalShare = true,
                                    reusePreviousCache = false,
                                    subtitleOptions = selectedOptions,
                                    videoMaxHeight = videoMaxHeight,
                                    audioQualityOverride = audioQualityOverride,
                                    clipSection = clipSection,
                                )
                                when {
                                    queuePos > 0 -> queuedNoticePosition = queuePos
                                    workflowMode == WorkflowMode.WATCH_NOW -> showWatchNowNotice = true
                                    else -> finish()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty() else ""
            }
            Intent.ACTION_VIEW -> intent.dataString.orEmpty()
            else -> ""
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedMediaUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val out = LinkedHashSet<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type != "text/plain") {
                    val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    if (single != null) out.add(single)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }
                list?.forEach { out.add(it) }
                intent.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let { out.add(it) }
                    }
                }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.data
                val scheme = data?.scheme?.lowercase()
                if (data != null && (scheme == "content" || scheme == "file")) {
                    out.add(data)
                }
            }
        }
        return out.toList()
    }
}

@Composable
private fun LocalMediaProbingCard(
    label: String,
    onCancel: () -> Unit,
) {
    Surface(
        color = SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.65f)),
        modifier = Modifier
            .widthIn(min = 300.dp, max = 400.dp)
            .fillMaxWidth()
            .clickable { onCancel() },
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = SubcolabColors.GpuCyan,
                strokeWidth = 3.dp,
            )
            Text(
                text = label,
                color = SubcolabColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}



@Composable
private fun QueuedJobNotice(
    queuePosition: Int,
    onDismiss: () -> Unit,
) {
    Surface(
        color = SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
        modifier = Modifier
            .widthIn(min = 300.dp, max = 400.dp)
            .fillMaxWidth()
            .clickable { onDismiss() },
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = SubcolabColors.GpuCyan,
                modifier = Modifier.size(28.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Added as Queued No. $queuePosition",
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Text(
                    text = "Starts automatically after the current job finishes.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun WatchNowStartedNotice(
    onDismiss: () -> Unit,
) {
    Surface(
        color = SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.65f)),
        modifier = Modifier
            .widthIn(min = 300.dp, max = 400.dp)
            .fillMaxWidth()
            .clickable { onDismiss() },
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = SubcolabColors.SagePrimary,
                strokeWidth = 3.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "SUBCOLAB is translating...",
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Text(
                    text = "Please wait — the video will open automatically once initial subtitles are downloaded.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

private data class QuickLangChip(
    val code: String,
    val label: String,
    val weight: Float,
)

private val SHARE_QUICK_CHIPS = listOf(
    QuickLangChip("auto", "Auto", 0.78f),
    QuickLangChip("zh", "Chinese", 1.06f),
    QuickLangChip("ko", "Korean", 1.00f),
    QuickLangChip("ja", "Japanese", 1.16f),
)

private val SHARE_DEFAULT_VIDEO_OPTIONS = VideoFormatTier.entries.map { tier ->
    VideoFormatOption(tier = tier, actualHeight = tier.maxHeight, hintText = null)
}

private data class ShareAudioOptionUi(
    val pref: AudioQualityPreference,
    val shortLabel: String,
)

private val SHARE_AUDIO_OPTIONS = listOf(
    ShareAudioOptionUi(AudioQualityPreference.BEST_OVERALL, "Best Audio"),
    ShareAudioOptionUi(AudioQualityPreference.BEST_OPUS, "Best Opus"),
    ShareAudioOptionUi(AudioQualityPreference.BEST_MP3, "Best MP3"),
)

@Composable
private fun ShareOverlayCard(
    sharedUrl: String,
    initialLang: String,
    defaultCleanAudio: Boolean,
    defaultVocalBoost: Boolean,
    defaultHighPrecisionBeam: Boolean,
    defaultIncludeOriginalSubs: Boolean,
    defaultModelId: String,
    defaultTranscribeModelId: String = AiModelCatalog.DEFAULT_ASR_ID,
    defaultTranslateModelId: String = AiModelCatalog.DEFAULT_TRANSLATE_ID,
    customModels: List<ColabModelRecipe> = emptyList(),
    whisperJavUnlocked: Boolean = false,
    whisperJavVersion: String = AiModelCatalog.DEFAULT_WHISPERJAV_VERSION,
    defaultQualityMode: SubtitleQualityMode,
    defaultAudioQuality: AudioQualityPreference,
    videoFolders: List<PodcastFolder> = emptyList(),
    podcastFolders: List<PodcastFolder> = emptyList(),
    initialVideoDest: MediaDownloadDestination = MediaDownloadDestination.VIDEO,
    initialVideoFolderId: String? = null,
    initialAudioDest: MediaDownloadDestination = MediaDownloadDestination.AUDIO,
    initialAudioFolderId: String? = null,
    onSetVideoDest: (MediaDownloadDestination, String?) -> Unit = { _, _ -> },
    onSetAudioDest: (MediaDownloadDestination, String?) -> Unit = { _, _ -> },
    onInspectFormats: suspend () -> Result<InspectedMediaFormats>,
    onCancel: () -> Unit,
    onStartSaveMedia: ((WorkflowMode, Int, MediaClipSection?, AudioQualityPreference?, MediaDownloadDestination, String?) -> Unit)? = null,
    onStart: (SubtitleRetranslateOptions, WorkflowMode, Int, MediaClipSection?, AudioQualityPreference?) -> Unit,
) {
    var selectedLang by remember { mutableStateOf(initialLang) }
    var transcribeModelId by remember {
        mutableStateOf(
            AiModelCatalog.normalizeAsrModelId(
                defaultTranscribeModelId.ifBlank { defaultModelId },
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
    var highPrecisionBeam by remember { mutableStateOf(defaultHighPrecisionBeam) }
    var translateSettingsExpanded by remember { mutableStateOf(false) }
    var clipDraft by remember { mutableStateOf(MediaClipDraftState()) }
    val (resolvedClipSection, clipError) = clipDraft.resolve()
    var showLanguagePicker by remember { mutableStateOf(false) }

    var selectedVideoHeight by remember { mutableIntStateOf(VideoFormatTier.BEST.maxHeight) }
    var selectedAudioPref by remember { mutableStateOf(defaultAudioQuality) }
    var isProbingFormats by remember { mutableStateOf(false) }
    var inspectedFormats by remember { mutableStateOf<InspectedMediaFormats?>(null) }
    var formatProbeError by remember { mutableStateOf<String?>(null) }

    val availableVideoOptions = remember(inspectedFormats) {
        inspectedFormats?.videoFormatOptions?.takeIf { it.isNotEmpty() } ?: SHARE_DEFAULT_VIDEO_OPTIONS
    }
    LaunchedEffect(availableVideoOptions) {
        if (availableVideoOptions.none { it.tier.maxHeight == selectedVideoHeight }) {
            selectedVideoHeight = availableVideoOptions.firstOrNull()?.tier?.maxHeight ?: VideoFormatTier.BEST.maxHeight
        }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()

    fun buildOptions(): SubtitleRetranslateOptions {
        val normAsr = AiModelCatalog.normalizeAsrModelId(
            transcribeModelId,
            customModels,
            includeWhisperJav = whisperJavUnlocked,
        )
        val normTrans = AiModelCatalog.normalizeTranslateModelId(translateModelId, customModels)
        return SubtitleRetranslateOptions(
            sourceLang = selectedLang.ifBlank { "auto" },
            cleanAudio = cleanAudio,
            vocalBoost = vocalBoost,
            includeOriginal = defaultIncludeOriginalSubs,
            modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(normAsr)),
            beamSize = if (highPrecisionBeam) 8 else 5,
            qualityMode = qualityMode,
            transcribeModelId = normAsr,
            translateModelId = normTrans,
        )
    }

    val isCustomLangSelected = SHARE_QUICK_CHIPS.none { it.code.equals(selectedLang, ignoreCase = true) }

    Surface(
        color = SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
        modifier = Modifier
            .widthIn(min = 300.dp, max = 420.dp)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 1. Compact Header + Link preview chip + Cancel
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ClosedCaption,
                    contentDescription = null,
                    tint = SubcolabColors.SubtitleYellow,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "SUBCOLAB",
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Surface(
                    color = SubcolabColors.SurfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = sharedUrl.removePrefix("https://").removePrefix("http://").removePrefix("www."),
                        color = SubcolabColors.TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp),
                ) {
                    Text("Cancel", color = SubcolabColors.TextSecondary, fontSize = 12.sp)
                }
            }

            // 2. Top Tab Bar (Translate / Save Media)
            TabRow(
                selectedTabIndex = pagerState.currentPage,
                containerColor = SubcolabColors.SurfaceElevated,
                contentColor = SubcolabColors.SubtitleYellow,
                modifier = Modifier.fillMaxWidth(),
                indicator = { tabPositions ->
                    if (pagerState.currentPage < tabPositions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[pagerState.currentPage]),
                            height = 2.5.dp,
                            color = if (pagerState.currentPage == 0) SubcolabColors.SubtitleYellow else SubcolabColors.GpuCyan,
                        )
                    }
                },
                divider = {
                    HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.4f))
                },
            ) {
                Tab(
                    selected = pagerState.currentPage == 0,
                    onClick = { coroutineScope.launch { pagerState.animateScrollToPage(0) } },
                    selectedContentColor = SubcolabColors.SubtitleYellow,
                    unselectedContentColor = SubcolabColors.TextSecondary,
                    modifier = Modifier.height(32.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(
                            text = "Translate",
                            fontSize = 12.sp,
                            fontWeight = if (pagerState.currentPage == 0) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
                Tab(
                    selected = pagerState.currentPage == 1,
                    onClick = { coroutineScope.launch { pagerState.animateScrollToPage(1) } },
                    selectedContentColor = SubcolabColors.GpuCyan,
                    unselectedContentColor = SubcolabColors.TextSecondary,
                    modifier = Modifier.height(32.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(
                            text = "Save Media",
                            fontSize = 12.sp,
                            fontWeight = if (pagerState.currentPage == 1) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }

            // 3. Swipeable 2-Page Content
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                if (page == 0) {
                    val asrRecipe = AiModelCatalog.findRecipe(
                        transcribeModelId,
                        customModels,
                        includeWhisperJav = whisperJavUnlocked,
                        whisperJavVersion = whisperJavVersion,
                    )
                    val effTransId = AiModelCatalog.resolveEffectiveTranslateModelId(
                        asrModelId = transcribeModelId,
                        requestedTranslateModelId = translateModelId,
                        customModels = customModels,
                    )
                    val summaryFlags = buildList {
                        add(
                            asrRecipe?.displayName
                                ?.replace("Systran ", "")
                                ?.replace("Faster-Whisper ", "FW ")
                                ?.substringBefore(" (")
                                ?: transcribeModelId,
                        )
                        if (cleanAudio) add("Clean")
                        if (vocalBoost) add("Vocal")
                    }.joinToString(" • ")

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 500.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        // Single-Row Language Selector (Auto, Chinese, Korean, Japanese)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Language",
                                color = SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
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
                                        .clickable { showLanguagePicker = true }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Default.Search,
                                        contentDescription = null,
                                        tint = SubcolabColors.SkyTextStrong,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("All ~99", color = SubcolabColors.SkyTextStrong, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SHARE_QUICK_CHIPS.forEach { chip ->
                                val selected = selectedLang.equals(chip.code, ignoreCase = true)
                                Surface(
                                    onClick = { selectedLang = chip.code },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (selected) SubcolabColors.SubtitleYellowDark else SubcolabColors.SurfaceElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) SubcolabColors.SubtitleYellow else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                    ),
                                    modifier = Modifier
                                        .weight(chip.weight)
                                        .height(30.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                                        Text(
                                            text = chip.label,
                                            color = if (selected) SubcolabColors.SubtitleYellow else SubcolabColors.TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }

                        // Progressive disclosure: Model, Quality & Clean Audio settings
                        Surface(
                            color = SubcolabColors.SurfaceElevated.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { translateSettingsExpanded = !translateSettingsExpanded },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                        tint = SubcolabColors.SubtitleYellow,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Model & Audio Settings",
                                            color = SubcolabColors.TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = summaryFlags,
                                            color = SubcolabColors.TextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(
                                        imageVector = if (translateSettingsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }

                                AnimatedVisibility(visible = translateSettingsExpanded) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.4f))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            SubtitleQualityMode.entries.forEach { mode ->
                                                val selected = qualityMode == mode
                                                Surface(
                                                    onClick = { qualityMode = mode },
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.22f) else SubcolabColors.SurfaceDark,
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (selected) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(28.dp),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                                        Text(
                                                            text = mode.label,
                                                            color = if (selected) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                                                            fontSize = 10.sp,
                                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        Text(
                                            text = "ASR Model",
                                            color = SubcolabColors.TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp,
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            AiModelCatalog.transcribeModels(
                                                customModels,
                                                includeWhisperJav = whisperJavUnlocked,
                                                whisperJavVersion = whisperJavVersion,
                                            ).chunked(2).forEach { rowModels ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    rowModels.forEach { recipe ->
                                                        val selected = transcribeModelId.equals(recipe.id, ignoreCase = true)
                                                        val shortName = recipe.displayName
                                                            .replace("Systran ", "")
                                                            .replace("Faster-Whisper ", "FW ")
                                                        val chipLabel = if (recipe.version.isNotBlank()) {
                                                            "$shortName v${recipe.version.removePrefix("v")}"
                                                        } else {
                                                            shortName
                                                        }
                                                        Surface(
                                                            onClick = { transcribeModelId = recipe.id },
                                                            shape = RoundedCornerShape(8.dp),
                                                            color = if (selected) SubcolabColors.GpuCyanDark else SubcolabColors.SurfaceDark,
                                                            border = BorderStroke(
                                                                1.dp,
                                                                if (selected) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                            ),
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .height(30.dp),
                                                        ) {
                                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                                                Text(
                                                                    text = chipLabel,
                                                                    color = if (selected) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                                                    fontSize = 10.sp,
                                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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

                                        if (AiModelCatalog.hasCustomTranslateModels(customModels) &&
                                            !AiModelCatalog.isGeminiAsr(transcribeModelId, customModels)
                                        ) {
                                            Text(
                                                text = "Translate Model",
                                                color = SubcolabColors.TextPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.sp,
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                AiModelCatalog.translateModels(customModels).chunked(2).forEach { rowModels ->
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    ) {
                                                        rowModels.forEach { recipe ->
                                                            val selected = translateModelId.equals(recipe.id, ignoreCase = true)
                                                            Surface(
                                                                onClick = { translateModelId = recipe.id },
                                                                shape = RoundedCornerShape(8.dp),
                                                                color = if (selected) SubcolabColors.SubtitleYellowDark else SubcolabColors.SurfaceDark,
                                                                border = BorderStroke(
                                                                    1.dp,
                                                                    if (selected) SubcolabColors.SubtitleYellow else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                                                ),
                                                                modifier = Modifier
                                                                    .weight(1f)
                                                                    .height(30.dp),
                                                            ) {
                                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                                                    Text(
                                                                        text = recipe.displayName.replace(" (GGUF Q4_K_M)", "").replace(" Distilled", ""),
                                                                        color = if (selected) SubcolabColors.SubtitleYellow else SubcolabColors.TextPrimary,
                                                                        fontSize = 10.sp,
                                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
                                        if (asrRecipe?.asrOnlyRequiresTranslator == true && translateModelId == AiModelCatalog.DEFAULT_TRANSLATE_ID) {
                                            Text(
                                                text = "Auto translator: ${AiModelCatalog.findRecipe(effTransId, customModels)?.displayName ?: effTransId}",
                                                color = SubcolabColors.GpuCyan,
                                                fontSize = 10.sp,
                                            )
                                        }

                                        val beamApplicable = AiModelCatalog.isFasterWhisperAdapter(transcribeModelId, customModels)
                                        ShareOptionSwitchRow(
                                            title = "Clean Audio",
                                            subtitle = "Noise reduction & loudness boost",
                                            checked = cleanAudio,
                                            activeTrackColor = SubcolabColors.GpuCyan,
                                            onCheckedChange = { cleanAudio = it },
                                        )
                                        ShareOptionSwitchRow(
                                            title = "Vocal Boost / Cut Music",
                                            subtitle = "Isolate voice over BGM",
                                            checked = vocalBoost,
                                            activeTrackColor = SubcolabColors.GpuCyan,
                                            onCheckedChange = { vocalBoost = it },
                                        )
                                        ShareOptionSwitchRow(
                                            title = "High-Precision Beam (Whisper)",
                                            subtitle = if (beamApplicable) "Beam 8 accuracy" else "Not Whisper",
                                            checked = highPrecisionBeam,
                                            activeTrackColor = SubcolabColors.SubtitleYellow,
                                            enabled = beamApplicable,
                                            onCheckedChange = { highPrecisionBeam = it },
                                        )
                                    }
                                }
                            }
                        }

                        ClipSectionSelector(
                            draft = clipDraft,
                            onDraftChange = { transform -> clipDraft = transform(clipDraft) },
                            compact = true,
                        )

                        // Download / Watch Now
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onStart(
                                        buildOptions(),
                                        WorkflowMode.DOWNLOAD_AND_TRANSLATE,
                                        VideoFormatTier.BEST.maxHeight,
                                        resolvedClipSection,
                                        null,
                                    )
                                },
                                enabled = clipError == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp),
                                shape = RoundedCornerShape(11.dp),
                                border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.8f)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    tint = SubcolabColors.SkyTextStrong,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Download",
                                    color = SubcolabColors.SkyTextStrong,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Button(
                                onClick = {
                                    onStart(
                                        buildOptions(),
                                        WorkflowMode.WATCH_NOW,
                                        VideoFormatTier.BEST.maxHeight,
                                        resolvedClipSection,
                                        null,
                                    )
                                },
                                enabled = clipError == null,
                                modifier = Modifier
                                    .weight(1.05f)
                                    .height(42.dp),
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SubcolabColors.SagePrimary,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Watch Now",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                } else {
                    // Tab 2: Save Media (Direct Video + Audio / Audio Only — phone network only)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 500.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Compact Check Formats bar + status
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Video + Audio",
                                color = SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                            )
                            OutlinedButton(
                                onClick = {
                                    if (!isProbingFormats) {
                                        isProbingFormats = true
                                        formatProbeError = null
                                        coroutineScope.launch {
                                            onInspectFormats()
                                                .onSuccess { res ->
                                                    inspectedFormats = res
                                                    formatProbeError = null
                                                }
                                                .onFailure { err ->
                                                    formatProbeError = err.message ?: "Format check failed"
                                                }
                                            isProbingFormats = false
                                        }
                                    }
                                },
                                enabled = !isProbingFormats,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp),
                            ) {
                                if (isProbingFormats) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        color = SubcolabColors.GpuCyan,
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("Checking...", color = SubcolabColors.GpuCyan, fontSize = 10.sp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        tint = SubcolabColors.GpuCyan,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (inspectedFormats != null) "Recheck" else "Check Formats",
                                        color = SubcolabColors.GpuCyan,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        formatProbeError?.let { err ->
                            Text(
                                text = err,
                                color = SubcolabColors.DangerRed,
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                            )
                        }

                        // Video Format Chips (strictly filtered when probed; preselects Best Video)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            availableVideoOptions.forEach { option ->
                                val selected = selectedVideoHeight == option.tier.maxHeight
                                Surface(
                                    onClick = { selectedVideoHeight = option.tier.maxHeight },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (selected) SubcolabColors.GpuCyanDark else SubcolabColors.SurfaceElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                                        Text(
                                            text = option.tier.label,
                                            color = if (selected) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                            fontSize = 10.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                        availableVideoOptions
                            .firstOrNull { it.tier.maxHeight == selectedVideoHeight }
                            ?.hintText
                            ?.let { hint ->
                                Text(
                                    text = "Selected video stream: $hint (with audio)",
                                    color = SubcolabColors.GpuCyan,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                        // Audio Quality Selection (Best Audio / Best Opus / Best MP3)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Audio-Only Quality",
                                color = SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                SHARE_AUDIO_OPTIONS.forEach { opt ->
                                    val selected = selectedAudioPref == opt.pref
                                    Surface(
                                        onClick = { selectedAudioPref = opt.pref },
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.22f) else SubcolabColors.SurfaceElevated,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(30.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                                            Text(
                                                text = opt.shortLabel,
                                                color = if (selected) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                                                fontSize = 10.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }
                            inspectedFormats?.audioFormats?.firstOrNull()?.let { bestAudio ->
                                Text(
                                    text = "Top audio stream: ${bestAudio.label}",
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        ClipSectionSelector(
                            draft = clipDraft,
                            onDraftChange = { transform -> clipDraft = transform(clipDraft) },
                            compact = true,
                        )

                        // Compact 1-tap destination chips (remembered per type; zero extra dialog)
                        var selectedVideoDest by remember(initialVideoDest) { mutableStateOf(initialVideoDest) }
                        var selectedVideoFolderId by remember(initialVideoDest, initialVideoFolderId) { mutableStateOf(initialVideoFolderId) }
                        var selectedAudioDest by remember(initialAudioDest) { mutableStateOf(initialAudioDest) }
                        var selectedAudioFolderId by remember(initialAudioDest, initialAudioFolderId) { mutableStateOf(initialAudioFolderId) }
                        var showVideoFolderDropdown by remember { mutableStateOf(false) }
                        var showAudioFolderDropdown by remember { mutableStateOf(false) }
                        val videoFolderPool = if (selectedVideoDest == MediaDownloadDestination.PODCASTS) podcastFolders else videoFolders
                        val audioFolderPool = if (selectedAudioDest == MediaDownloadDestination.PODCASTS) podcastFolders else emptyList()

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Video →", color = SubcolabColors.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                DownloadDestinationRouter.validDestinationsForVideo().forEach { dest ->
                                    val isSel = selectedVideoDest == dest
                                    Surface(
                                        onClick = {
                                            selectedVideoDest = dest
                                            selectedVideoFolderId = null
                                            onSetVideoDest(dest, null)
                                        },
                                        shape = RoundedCornerShape(7.dp),
                                        color = if (isSel) SubcolabColors.GpuCyanDark else SubcolabColors.SurfaceElevated,
                                        border = BorderStroke(1.dp, if (isSel) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
                                        modifier = Modifier.height(24.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                            Text(
                                                text = dest.label,
                                                color = if (isSel) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                                                fontSize = 10.sp,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            )
                                        }
                                    }
                                }
                                if (videoFolderPool.isNotEmpty()) {
                                    Box {
                                        val fname = selectedVideoFolderId?.let { id -> videoFolderPool.firstOrNull { it.id == id }?.name } ?: "Root"
                                        Surface(
                                            onClick = { showVideoFolderDropdown = true },
                                            shape = RoundedCornerShape(7.dp),
                                            color = SubcolabColors.SurfaceElevated,
                                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
                                            modifier = Modifier.height(24.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
                                                Icon(Icons.Default.Folder, contentDescription = null, tint = SubcolabColors.TextSecondary, modifier = Modifier.size(11.dp))
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(fname, color = SubcolabColors.TextSecondary, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        DropdownMenu(expanded = showVideoFolderDropdown, onDismissRequest = { showVideoFolderDropdown = false }) {
                                            DropdownMenuItem(
                                                text = { Text("Root") },
                                                onClick = {
                                                    showVideoFolderDropdown = false
                                                    selectedVideoFolderId = null
                                                    onSetVideoDest(selectedVideoDest, null)
                                                },
                                            )
                                            videoFolderPool.sortedBy { MediaFolderTree.breadcrumbLabel(videoFolderPool, it.id).lowercase() }.forEach { f ->
                                                DropdownMenuItem(
                                                    text = { Text(MediaFolderTree.breadcrumbLabel(videoFolderPool, f.id)) },
                                                    onClick = {
                                                        showVideoFolderDropdown = false
                                                        selectedVideoFolderId = f.id
                                                        onSetVideoDest(selectedVideoDest, f.id)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Audio →", color = SubcolabColors.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                DownloadDestinationRouter.validDestinationsForAudio().forEach { dest ->
                                    val isSel = selectedAudioDest == dest
                                    Surface(
                                        onClick = {
                                            selectedAudioDest = dest
                                            selectedAudioFolderId = null
                                            onSetAudioDest(dest, null)
                                        },
                                        shape = RoundedCornerShape(7.dp),
                                        color = if (isSel) SubcolabColors.SagePrimary.copy(alpha = 0.22f) else SubcolabColors.SurfaceElevated,
                                        border = BorderStroke(1.dp, if (isSel) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
                                        modifier = Modifier.height(24.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                            Text(
                                                text = dest.label,
                                                color = if (isSel) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                                                fontSize = 10.sp,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            )
                                        }
                                    }
                                }
                                if (audioFolderPool.isNotEmpty()) {
                                    Box {
                                        val fname = selectedAudioFolderId?.let { id -> audioFolderPool.firstOrNull { it.id == id }?.name } ?: "Root"
                                        Surface(
                                            onClick = { showAudioFolderDropdown = true },
                                            shape = RoundedCornerShape(7.dp),
                                            color = SubcolabColors.SurfaceElevated,
                                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
                                            modifier = Modifier.height(24.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
                                                Icon(Icons.Default.Folder, contentDescription = null, tint = SubcolabColors.TextSecondary, modifier = Modifier.size(11.dp))
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(fname, color = SubcolabColors.TextSecondary, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        DropdownMenu(expanded = showAudioFolderDropdown, onDismissRequest = { showAudioFolderDropdown = false }) {
                                            DropdownMenuItem(
                                                text = { Text("Root") },
                                                onClick = {
                                                    showAudioFolderDropdown = false
                                                    selectedAudioFolderId = null
                                                    onSetAudioDest(selectedAudioDest, null)
                                                },
                                            )
                                            audioFolderPool.sortedBy { MediaFolderTree.breadcrumbLabel(audioFolderPool, it.id).lowercase() }.forEach { f ->
                                                DropdownMenuItem(
                                                    text = { Text(MediaFolderTree.breadcrumbLabel(audioFolderPool, f.id)) },
                                                    onClick = {
                                                        showAudioFolderDropdown = false
                                                        selectedAudioFolderId = f.id
                                                        onSetAudioDest(selectedAudioDest, f.id)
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    if (onStartSaveMedia != null) {
                                        onStartSaveMedia(
                                            WorkflowMode.DIRECT_VIDEO_ONLY,
                                            selectedVideoHeight,
                                            resolvedClipSection,
                                            null,
                                            selectedVideoDest,
                                            selectedVideoFolderId,
                                        )
                                    } else {
                                        onStart(
                                            buildOptions(),
                                            WorkflowMode.DIRECT_VIDEO_ONLY,
                                            selectedVideoHeight,
                                            resolvedClipSection,
                                            null,
                                        )
                                    }
                                },
                                enabled = clipError == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp),
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SubcolabColors.GpuCyan,
                                    contentColor = SubcolabColors.Obsidian,
                                ),
                            ) {
                                Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Download Video",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Button(
                                onClick = {
                                    if (onStartSaveMedia != null) {
                                        onStartSaveMedia(
                                            WorkflowMode.DIRECT_AUDIO_ONLY,
                                            VideoFormatTier.BEST.maxHeight,
                                            resolvedClipSection,
                                            selectedAudioPref,
                                            selectedAudioDest,
                                            selectedAudioFolderId,
                                        )
                                    } else {
                                        onStart(
                                            buildOptions(),
                                            WorkflowMode.DIRECT_AUDIO_ONLY,
                                            VideoFormatTier.BEST.maxHeight,
                                            resolvedClipSection,
                                            selectedAudioPref,
                                        )
                                    }
                                },
                                enabled = clipError == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp),
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SubcolabColors.SagePrimary,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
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

    if (showLanguagePicker) {
        ShareLanguagePickerDialog(
            onSelect = { code ->
                selectedLang = code
                showLanguagePicker = false
            },
            onDismiss = { showLanguagePicker = false },
        )
    }
}

@Composable
private fun ShareLanguagePickerDialog(
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    val filtered = remember(searchQuery) { WhisperLanguages.search(searchQuery) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Source Language",
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Type language or ISO code") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(filtered) { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(lang.code) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = lang.name,
                                color = SubcolabColors.TextPrimary,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = lang.code,
                                color = SubcolabColors.GpuCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareOptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    activeTrackColor: Color,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable { onCheckedChange(!checked) } else Modifier)
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                fontSize = 10.sp,
                color = SubcolabColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.scale(0.84f),
            colors = SwitchDefaults.colors(checkedTrackColor = activeTrackColor),
        )
    }
}
