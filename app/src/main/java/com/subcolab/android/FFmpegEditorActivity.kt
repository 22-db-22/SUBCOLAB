package com.subcolab.android

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.subcolab.android.media.AudioLibraryScanner
import com.subcolab.android.media.ClipMediaInfo
import com.subcolab.android.media.FfmpegCutMergeEngine
import com.subcolab.android.media.FfmpegEditOutcome
import com.subcolab.android.media.MergeCompatibilityResult
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.ui.theme.SubcolabTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Compact, battery-efficient full-screen FFmpeg Cut & Merge editor.
 * Zero bloat: strictly Cut (default lossless `-c copy` + optional exact cut) and
 * Merge (SUBCOLAB Library or Local Drive, automatic compatibility check, confirmed re-encode fallback).
 */
class FFmpegEditorActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_FILE_PATH = "extra_file_path"
        const val EXTRA_DISPLAY_NAME = "extra_display_name"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        const val EXTRA_DURATION_MS = "extra_duration_ms"

        fun launch(
            context: Context,
            uriString: String,
            filePath: String? = null,
            displayName: String,
            isVideo: Boolean,
            durationMs: Long = 0L,
        ) {
            val intent = Intent(context, FFmpegEditorActivity::class.java).apply {
                putExtra(EXTRA_URI, uriString)
                putExtra(EXTRA_FILE_PATH, filePath)
                putExtra(EXTRA_DISPLAY_NAME, displayName)
                putExtra(EXTRA_IS_VIDEO, isVideo)
                putExtra(EXTRA_DURATION_MS, durationMs)
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialUri = intent?.getStringExtra(EXTRA_URI).orEmpty()
        val initialPath = intent?.getStringExtra(EXTRA_FILE_PATH)
        val initialName = intent?.getStringExtra(EXTRA_DISPLAY_NAME).orEmpty().ifBlank { "Media" }
        val isVideo = intent?.getBooleanExtra(EXTRA_IS_VIDEO, false) ?: false
        val initialDurationMs = intent?.getLongExtra(EXTRA_DURATION_MS, 0L) ?: 0L

        if (initialUri.isBlank() && initialPath.isNullOrBlank()) {
            Toast.makeText(this, "No media file selected.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val app = application as SubcolabApp
        val themeMode = app.settingsRepository.settings.value.themeMode

        setContent {
            SubcolabTheme(themeMode = themeMode) {
                FFmpegEditorScreen(
                    app = app,
                    initialUri = initialUri,
                    initialPath = initialPath,
                    initialName = initialName,
                    isVideo = isVideo,
                    initialDurationMs = initialDurationMs,
                    onClose = { finish() },
                )
            }
        }
    }
}

private data class LibraryPickerCandidate(
    val id: String,
    val title: String,
    val subtitle: String,
    val uriString: String,
    val filePath: String?,
    val isVideo: Boolean,
)

@Composable
private fun FFmpegEditorScreen(
    app: SubcolabApp,
    initialUri: String,
    initialPath: String?,
    initialName: String,
    isVideo: Boolean,
    initialDurationMs: Long,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Cut, 1 = Merge
    var primaryClip by remember {
        mutableStateOf(
            ClipMediaInfo(
                uriString = initialUri,
                filePath = initialPath,
                displayName = initialName,
                isVideo = isVideo,
                durationMs = initialDurationMs,
            ),
        )
    }
    val mergeClips = remember { mutableStateListOf<ClipMediaInfo>() }
    var isInspecting by remember { mutableStateOf(true) }

    // Cut inputs
    var startText by remember { mutableStateOf("00:00:00") }
    var endText by remember {
        mutableStateOf(if (initialDurationMs > 0L) FfmpegCutMergeEngine.formatMsToHms(initialDurationMs) else "")
    }
    var exactCut by remember { mutableStateOf(false) }

    // Playback preview state
    var previewPosMs by remember { mutableLongStateOf(0L) }
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var audioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    // Add clips dialogs
    var showAddClipsChooser by remember { mutableStateOf(false) }
    var showLibraryPicker by remember { mutableStateOf(false) }
    var libraryCandidates by remember { mutableStateOf<List<LibraryPickerCandidate>>(emptyList()) }
    var isLoadingLibrary by remember { mutableStateOf(false) }

    // Execution state
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var jobStatus by remember { mutableStateOf("") }
    var jobProgress by remember { mutableFloatStateOf(0f) }
    var lastOutcome by remember { mutableStateOf<FfmpegEditOutcome?>(null) }
    var lastError by remember { mutableStateOf<String?>(null) }

    val isRunning = activeJob?.isActive == true

    // Inspect initial clip once
    LaunchedEffect(initialUri, initialPath) {
        isInspecting = true
        val inspected = FfmpegCutMergeEngine.inspectClip(
            context = context,
            uriString = initialUri.ifBlank { Uri.fromFile(java.io.File(initialPath!!)).toString() },
            filePath = initialPath,
            displayName = initialName,
            isVideo = isVideo,
        )
        primaryClip = inspected
        if (mergeClips.isEmpty()) {
            mergeClips.add(inspected)
        }
        if (endText.isBlank() && inspected.durationMs > 0L) {
            endText = FfmpegCutMergeEngine.formatMsToHms(inspected.durationMs)
        }
        isInspecting = false
    }

    // Audio preview player lifecycle
    DisposableEffect(isVideo, primaryClip.uriString) {
        if (!isVideo) {
            val mp = MediaPlayer()
            runCatching {
                val uri = Uri.parse(primaryClip.uriString)
                if (!primaryClip.filePath.isNullOrBlank()) {
                    mp.setDataSource(primaryClip.filePath)
                } else {
                    mp.setDataSource(context, uri)
                }
                mp.prepare()
                mp.setOnCompletionListener { isPreviewPlaying = false }
                audioPlayer = mp
            }.onFailure {
                runCatching { mp.release() }
            }
        }
        onDispose {
            audioPlayer?.let { runCatching { it.stop() }; runCatching { it.release() } }
            audioPlayer = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isPreviewPlaying = false
            activeJob?.cancel()
            activeJob = null
            videoViewRef?.let { runCatching { it.stopPlayback() } }
            videoViewRef = null
            libraryCandidates = emptyList()
        }
    }

    // Poll preview playhead lightly while playing
    LaunchedEffect(isPreviewPlaying, isVideo) {
        while (isPreviewPlaying) {
            val pos = if (isVideo) {
                videoViewRef?.currentPosition?.toLong() ?: 0L
            } else {
                audioPlayer?.currentPosition?.toLong() ?: 0L
            }
            previewPosMs = pos.coerceAtLeast(0L)
            delay(400L)
        }
    }

    // Multi-document local drive picker
    val localDrivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isInspecting = true
            for (uri in uris) {
                val displayName = resolveUriDisplayName(context, uri)
                val info = FfmpegCutMergeEngine.inspectClip(
                    context = context,
                    uriString = uri.toString(),
                    filePath = null,
                    displayName = displayName,
                    isVideo = isVideo,
                )
                mergeClips.add(info)
            }
            isInspecting = false
        }
    }

    fun openSubcolabLibraryPicker() {
        showLibraryPicker = true
        isLoadingLibrary = true
        scope.launch {
            val items = withContext(Dispatchers.IO) {
                if (isVideo) {
                    app.coordinator.state.value.savedPacks
                        .filter { !it.isHiddenInVault && !it.isCancelled && !it.isError && it.hasVideo }
                        .mapNotNull { pack ->
                            val uriStr = pack.mp4UriString?.takeIf { it.isNotBlank() }
                                ?: pack.internalVideoPath?.takeIf { it.isNotBlank() }
                                ?: return@mapNotNull null
                            LibraryPickerCandidate(
                                id = pack.effectiveId,
                                title = pack.displayName,
                                subtitle = if (pack.videoResolution > 0) "${pack.videoResolution}p" else "Video",
                                uriString = uriStr,
                                filePath = pack.internalVideoPath,
                                isVideo = true,
                            )
                        }
                } else {
                    val audioPacks = app.coordinator.state.value.savedPacks
                        .filter { !it.isHiddenInVault && !it.isCancelled && !it.isError && it.hasAudioTrack }
                    val scanned = AudioLibraryScanner.scanRawAudioLibrary(
                        context = context,
                        savedPacks = audioPacks,
                        customFolders = app.settingsRepository.settings.value.customAudioFolders,
                    )
                    scanned.map { tr ->
                        LibraryPickerCandidate(
                            id = tr.id,
                            title = tr.title,
                            subtitle = listOfNotNull(tr.artist, tr.ext.uppercase()).joinToString(" • "),
                            uriString = tr.uriString,
                            filePath = tr.filePath,
                            isVideo = false,
                        )
                    }
                }
            }
            libraryCandidates = items
            isLoadingLibrary = false
        }
    }

    val compatibility = remember(mergeClips.toList(), isVideo) {
        FfmpegCutMergeEngine.inspectCompatibility(mergeClips, isVideo)
    }

    Surface(
        color = SubcolabColors.BackgroundDark,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    activeJob?.cancel()
                    onClose()
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close editor",
                        tint = SubcolabColors.TextPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "FFmpeg Editor",
                        color = SubcolabColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = primaryClip.displayName,
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    color = SubcolabColors.SurfaceElevated,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = if (isVideo) "VIDEO" else "AUDIO",
                        color = if (isVideo) SubcolabColors.GpuCyan else SubcolabColors.SagePrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            // Cut / Merge Mode Selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModePillButton(
                    label = "Cut",
                    icon = Icons.Default.ContentCut,
                    selected = selectedTab == 0,
                    onClick = { if (!isRunning) selectedTab = 0 },
                    modifier = Modifier.weight(1f),
                )
                ModePillButton(
                    label = "Merge (${mergeClips.size})",
                    icon = Icons.Default.MergeType,
                    selected = selectedTab == 1,
                    onClick = { if (!isRunning) selectedTab = 1 },
                    modifier = Modifier.weight(1f),
                )
            }

            // Main Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (selectedTab == 0) {
                    // ---- CUT MODE ----
                    Surface(
                        color = SubcolabColors.SurfaceDark,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isVideo) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.Black),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AndroidView(
                                        factory = { ctx ->
                                            VideoView(ctx).apply {
                                                setVideoURI(Uri.parse(primaryClip.uriString))
                                                setOnPreparedListener { mp ->
                                                    mp.setVolume(1f, 1f)
                                                    seekTo(0)
                                                }
                                                setOnCompletionListener { isPreviewPlaying = false }
                                                videoViewRef = this
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            if (isVideo) {
                                                val vv = videoViewRef
                                                if (vv != null) {
                                                    if (vv.isPlaying) {
                                                        vv.pause()
                                                        isPreviewPlaying = false
                                                    } else {
                                                        vv.start()
                                                        isPreviewPlaying = true
                                                    }
                                                }
                                            } else {
                                                val mp = audioPlayer
                                                if (mp != null) {
                                                    if (mp.isPlaying) {
                                                        mp.pause()
                                                        isPreviewPlaying = false
                                                    } else {
                                                        mp.start()
                                                        isPreviewPlaying = true
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (isPreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "Preview",
                                            tint = SubcolabColors.SagePrimary,
                                        )
                                    }
                                    Text(
                                        text = "${FfmpegCutMergeEngine.formatMsToHms(previewPosMs)} / ${if (primaryClip.durationMs > 0L) FfmpegCutMergeEngine.formatMsToHms(primaryClip.durationMs) else "--:--:--"}",
                                        color = SubcolabColors.TextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = primaryClip.shortSpecLabel(),
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Timestamp Inputs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                value = startText,
                                onValueChange = { startText = it },
                                label = { Text("Start (HH:MM:SS)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(
                                onClick = { startText = FfmpegCutMergeEngine.formatMsToHms(previewPosMs) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Text("Use current", fontSize = 11.sp, color = SubcolabColors.GpuCyan)
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                value = endText,
                                onValueChange = { endText = it },
                                label = { Text("End (HH:MM:SS)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(
                                onClick = { endText = FfmpegCutMergeEngine.formatMsToHms(previewPosMs) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Text("Use current", fontSize = 11.sp, color = SubcolabColors.GpuCyan)
                            }
                        }
                    }

                    // Exact Cut Toggle (OFF by default)
                    Surface(
                        color = SubcolabColors.SurfaceDark,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Exact cut (slower, uses more battery)",
                                    color = SubcolabColors.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = exactCut,
                                    onCheckedChange = { exactCut = it },
                                    enabled = !isRunning,
                                )
                            }
                            if (!exactCut) {
                                Text(
                                    text = "Instant cut — snaps to nearest keyframe",
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }

                    val (validRange, rangeErr) = FfmpegCutMergeEngine.validateCutRange(
                        startRaw = startText,
                        endRaw = endText,
                        durationMs = primaryClip.durationMs,
                    )
                    if (rangeErr != null && endText.isNotBlank()) {
                        Text(text = rangeErr, color = SubcolabColors.DangerRed, fontSize = 11.5.sp)
                    }

                    Button(
                        onClick = {
                            val range = validRange ?: run {
                                Toast.makeText(context, rangeErr ?: "Check Start & End timestamps.", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            lastOutcome = null
                            lastError = null
                            jobProgress = 0f
                            jobStatus = "Starting cut..."
                            activeJob = scope.launch {
                                val res = FfmpegCutMergeEngine.executeCut(
                                    context = context,
                                    clip = primaryClip,
                                    startMs = range.first,
                                    endMs = range.second,
                                    exactReencode = exactCut,
                                    onStatus = { jobStatus = it },
                                    onProgress = { jobProgress = it },
                                )
                                res.onSuccess { outcome ->
                                    lastOutcome = outcome
                                    if (!outcome.isVideo) {
                                        app.coordinator.refreshLocalMediaPacksAfterPermissionGrant()
                                    }
                                    Toast.makeText(context, "Saved to ${outcome.savedMedia.displayPath}", Toast.LENGTH_LONG).show()
                                }.onFailure { err ->
                                    lastError = err.message ?: "Cut failed"
                                }
                            }
                        },
                        enabled = !isRunning && !isInspecting && validRange != null,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.SagePrimary),
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (exactCut) "Exact Cut & Save" else "Instant Cut & Save",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    // ---- MERGE MODE ----
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Clip Order (${mergeClips.size})",
                            color = SubcolabColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                        )
                        OutlinedButton(
                            onClick = { showAddClipsChooser = true },
                            enabled = !isRunning,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Clips", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (mergeClips.isEmpty()) {
                        Text(
                            text = "Tap + Add Clips to merge multiple files.",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    } else {
                        mergeClips.forEachIndexed { idx, clip ->
                            Surface(
                                color = SubcolabColors.SurfaceDark,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = SubcolabColors.GpuCyan,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = clip.displayName,
                                            color = SubcolabColors.TextPrimary,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = clip.shortSpecLabel(),
                                            color = SubcolabColors.TextSecondary,
                                            fontSize = 10.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (idx > 0) {
                                                val item = mergeClips.removeAt(idx)
                                                mergeClips.add(idx - 1, item)
                                            }
                                        },
                                        enabled = !isRunning && idx > 0,
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            if (idx < mergeClips.lastIndex) {
                                                val item = mergeClips.removeAt(idx)
                                                mergeClips.add(idx + 1, item)
                                            }
                                        },
                                        enabled = !isRunning && idx < mergeClips.lastIndex,
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { mergeClips.removeAt(idx) },
                                        enabled = !isRunning,
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove", tint = SubcolabColors.DangerRed, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Compatibility status banner
                    when (val compat = compatibility) {
                        is MergeCompatibilityResult.NotEnoughClips -> {
                            Text(
                                text = "Add at least 1 more clip to enable merging.",
                                color = SubcolabColors.TextSecondary,
                                fontSize = 11.5.sp,
                            )
                        }
                        is MergeCompatibilityResult.Compatible -> {
                            Surface(
                                color = SubcolabColors.SuccessGreen.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SubcolabColors.SuccessGreen.copy(alpha = 0.45f)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SubcolabColors.SuccessGreen, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Clips match • Instant lossless merge (-c copy)",
                                        color = SubcolabColors.SuccessGreen,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    lastOutcome = null
                                    lastError = null
                                    jobProgress = 0f
                                    jobStatus = "Starting lossless merge..."
                                    val snapshot = mergeClips.toList()
                                    activeJob = scope.launch {
                                        FfmpegCutMergeEngine.executeMerge(
                                            context = context,
                                            clips = snapshot,
                                            isVideo = isVideo,
                                            reencodeIfNeeded = false,
                                            onStatus = { jobStatus = it },
                                            onProgress = { jobProgress = it },
                                        ).onSuccess { outcome ->
                                            lastOutcome = outcome
                                            Toast.makeText(context, "Saved to ${outcome.savedMedia.displayPath}", Toast.LENGTH_LONG).show()
                                        }.onFailure { err ->
                                            lastError = err.message ?: "Merge failed"
                                        }
                                    }
                                },
                                enabled = !isRunning && !isInspecting,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.SagePrimary),
                            ) {
                                Icon(Icons.Default.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Merge & Save", fontWeight = FontWeight.Bold)
                            }
                        }
                        is MergeCompatibilityResult.Mismatch -> {
                            Surface(
                                color = SubcolabColors.SubtitleYellow.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.55f)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = SubcolabColors.SubtitleYellow, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "Clips cannot be stream-copied directly",
                                            color = SubcolabColors.SubtitleYellow,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    compat.reasons.forEach { reason ->
                                        Text(
                                            text = "• $reason",
                                            color = SubcolabColors.TextPrimary,
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            }
                            Button(
                                onClick = {
                                    lastOutcome = null
                                    lastError = null
                                    jobProgress = 0f
                                    jobStatus = "Preparing re-encode & merge..."
                                    val snapshot = mergeClips.toList()
                                    activeJob = scope.launch {
                                        FfmpegCutMergeEngine.executeMerge(
                                            context = context,
                                            clips = snapshot,
                                            isVideo = isVideo,
                                            reencodeIfNeeded = true,
                                            onStatus = { jobStatus = it },
                                            onProgress = { jobProgress = it },
                                        ).onSuccess { outcome ->
                                            lastOutcome = outcome
                                            Toast.makeText(context, "Saved to ${outcome.savedMedia.displayPath}", Toast.LENGTH_LONG).show()
                                        }.onFailure { err ->
                                            lastError = err.message ?: "Re-encode & merge failed"
                                        }
                                    }
                                },
                                enabled = !isRunning && !isInspecting,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.SubtitleYellow, contentColor = Color.Black),
                            ) {
                                Icon(Icons.Default.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Re-encode & Merge (slower)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Active Progress + Cancel
                if (isRunning) {
                    Surface(
                        color = SubcolabColors.SurfaceDark,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = jobStatus.ifBlank { "Working..." },
                                    color = SubcolabColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { activeJob?.cancel() }) {
                                    Text("Cancel", color = SubcolabColors.DangerRed, fontWeight = FontWeight.Bold)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { jobProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "${(jobProgress * 100f).toInt()}%",
                                color = SubcolabColors.TextSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                if (isInspecting && !isRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Inspecting clip streams...", color = SubcolabColors.TextSecondary, fontSize = 11.5.sp)
                    }
                }

                lastOutcome?.let { outcome ->
                    Surface(
                        color = SubcolabColors.SuccessGreen.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.SuccessGreen.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Saved!", color = SubcolabColors.SuccessGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(outcome.savedMedia.displayPath, color = SubcolabColors.TextPrimary, fontSize = 12.sp)
                            Text("Mode: ${outcome.encoderSummary}", color = SubcolabColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }

                lastError?.let { errMsg ->
                    Surface(
                        color = SubcolabColors.DangerRed.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = errMsg,
                            color = SubcolabColors.DangerRed,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }

    if (showAddClipsChooser) {
        AlertDialog(
            onDismissRequest = { showAddClipsChooser = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Add Clips From", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showAddClipsChooser = false
                            openSubcolabLibraryPicker()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = if (isVideo) Icons.Default.VideoLibrary else Icons.Default.MusicNote,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("SUBCOLAB Library")
                    }
                    OutlinedButton(
                        onClick = {
                            showAddClipsChooser = false
                            localDrivePicker.launch(arrayOf(if (isVideo) "video/*" else "audio/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Local Drive")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddClipsChooser = false }) { Text("Close") }
            },
        )
    }

    if (showLibraryPicker) {
        val selectedIds = remember { mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { showLibraryPicker = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Select ${if (isVideo) "Videos" else "Audio Tracks"}", fontWeight = FontWeight.Bold) },
            text = {
                if (isLoadingLibrary) {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (libraryCandidates.isEmpty()) {
                    Text("No compatible items found in library.", color = SubcolabColors.TextSecondary, fontSize = 12.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(libraryCandidates, key = { it.id }) { item ->
                            val checked = item.id in selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedIds.remove(item.id) else selectedIds.add(item.id)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (it) {
                                            if (item.id !in selectedIds) selectedIds.add(item.id)
                                        } else selectedIds.remove(item.id)
                                    },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, color = SubcolabColors.TextPrimary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (item.subtitle.isNotBlank()) {
                                        Text(item.subtitle, color = SubcolabColors.TextSecondary, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showLibraryPicker = false }) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosen = libraryCandidates.filter { it.id in selectedIds }
                        showLibraryPicker = false
                        if (chosen.isNotEmpty()) {
                            scope.launch {
                                isInspecting = true
                                for (cand in chosen) {
                                    val info = FfmpegCutMergeEngine.inspectClip(
                                        context = context,
                                        uriString = cand.uriString,
                                        filePath = cand.filePath,
                                        displayName = cand.title,
                                        isVideo = cand.isVideo,
                                    )
                                    mergeClips.add(info)
                                }
                                isInspecting = false
                            }
                        }
                    },
                    enabled = selectedIds.isNotEmpty(),
                ) {
                    Text("Add (${selectedIds.size})")
                }
            },
        )
    }
}

@Composable
private fun ModePillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        color = if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.2f) else SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = if (selected) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private fun resolveUriDisplayName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "clip"
}
