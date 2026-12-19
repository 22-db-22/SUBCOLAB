package com.subcolab.android.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.StayCurrentLandscape
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.subcolab.android.model.JobPhase
import com.subcolab.android.model.JobProgressState
import com.subcolab.android.model.ReadyQueuedOffer
import com.subcolab.android.player.MpvPlayerController
import com.subcolab.android.player.ScrubPreviewMath
import com.subcolab.android.player.VideoFramePreviewExtractor
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.util.rememberCachedImageBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(
    jobState: JobProgressState,
    liveSrtRevision: Long,
    readyQueuedOffers: List<ReadyQueuedOffer> = emptyList(),
    subtitleFontSize: Int,
    subtitleDelaySec: Float = 0f,
    subtitleBorderSize: Int = 3,
    subtitleBoxEnabled: Boolean = false,
    playerSeekStepSec: Int = 10,
    isInPictureInPicture: Boolean,
    onEnterPip: () -> Unit,
    onOpenDebugLogs: () -> Unit = {},
    onPlayerVisibilityChange: (Boolean) -> Unit = {},
    onUpdateSubtitleDelay: (Float) -> Unit = {},
    onUpdateSubtitleFontSize: (Int) -> Unit = {},
    onUpdateSubtitleStyle: (Int, Boolean) -> Unit = { _, _ -> },
    onRetryStream: suspend () -> Pair<String, String?>? = { null },
    onSwitchToQueuedOffer: (String) -> Unit = {},
    onCancelQueuedOffer: (String) -> Unit = {},
    globalKeepScreenAwake: Boolean = false,
    initialSeekPositionMs: Long = 0L,
    onSaveResumePosition: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    onBack: () -> Unit,
) {
    val seekStepSec = playerSeekStepSec.coerceIn(5, 30)
    val seekStepDouble = seekStepSec.toDouble()
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val controller = remember { MpvPlayerController(context.applicationContext) }
    val framePreviewExtractor = remember { VideoFramePreviewExtractor(context.applicationContext) }
    val playerState by controller.uiState.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    var controlsVisible by remember { mutableStateOf(true) }
    var showSubSettingsPanel by remember { mutableStateOf(false) }
    var isRetrying by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(true) }
    var isLandscapeMode by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var isHorizontalScrubbing by remember { mutableStateOf(false) }
    var scrubOriginSec by remember { mutableDoubleStateOf(0.0) }
    var scrubValueSec by remember { mutableFloatStateOf(0f) }
    var scrubPreviewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var scrubPreviewLoading by remember { mutableStateOf(false) }
    var lastPlaybackKey by remember { mutableStateOf<String?>(null) }

    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIsBrightness by remember { mutableStateOf(true) }
    var doubleTapFeedbackLabel by remember { mutableStateOf<String?>(null) }

    val latestIsLandscapeMode by rememberUpdatedState(isLandscapeMode)
    val latestPositionSec by rememberUpdatedState(playerState.positionSec)
    val latestDurationSec by rememberUpdatedState(
        maxOf(playerState.durationSec, jobState.totalDurationSec, 0.0),
    )
    val latestOnSaveResume by rememberUpdatedState(onSaveResumePosition)
    var appliedInitialSeekKey by remember { mutableStateOf<String?>(null) }

    // Open directly in horizontal landscape; user can toggle vertical <-> horizontal anytime
    LaunchedEffect(isLandscapeMode, isFullscreen, isInPictureInPicture) {
        val window = activity?.window ?: return@LaunchedEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insetsController = WindowCompat.getInsetsController(window, view)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (!isInPictureInPicture) {
            activity.requestedOrientation = if (isLandscapeMode) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
        if (isFullscreen && !isInPictureInPicture) {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Initialize libmpv, keep screen awake during playback, and restore portrait + system bars on exit
    DisposableEffect(Unit) {
        onPlayerVisibilityChange(true)
        controller.initializeIfNeeded(
            subtitleFontSize = subtitleFontSize,
            subtitleDelaySec = subtitleDelaySec,
            subtitleBorderSize = subtitleBorderSize,
            subtitleBoxEnabled = subtitleBoxEnabled,
        )
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            onPlayerVisibilityChange(false)
            val window = activity?.window
            if (window != null) {
                if (!globalKeepScreenAwake) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                runCatching {
                    val lp = window.attributes
                    if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        window.attributes = lp
                    }
                }
                WindowCompat.getInsetsController(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val exitPosMs = (latestPositionSec * 1000.0).toLong()
            val exitDurMs = (latestDurationSec * 1000.0).toLong()
            if (exitPosMs >= 1_000L) {
                latestOnSaveResume(exitPosMs, exitDurMs)
            }
            framePreviewExtractor.release()
            controller.release()
        }
    }

    // Load offline MP4, smooth live stream (+ optional DASH audio), chunked stream, or local device content:// URI
    val playbackKey = jobState.currentUrl.ifBlank { jobState.activePackId ?: jobState.playableVideoSource.orEmpty() }
    LaunchedEffect(
        playerState.isInitialized,
        playbackKey,
        jobState.playableVideoSource,
        jobState.playableAudioSource,
        jobState.playableChunks.size,
        jobState.isChunkDownloadComplete,
        jobState.totalDurationSec,
    ) {
        if (playerState.isInitialized && (!jobState.playableVideoSource.isNullOrBlank() || jobState.playableChunks.isNotEmpty())) {
            if (lastPlaybackKey != null && lastPlaybackKey != playbackKey) {
                controller.prepareForNewVideo()
            }
            lastPlaybackKey = playbackKey
            controller.syncMediaState(
                stitchedSource = jobState.playableVideoSource,
                liveAudioUrl = jobState.playableAudioSource,
                chunks = jobState.playableChunks,
                totalDurationSec = jobState.totalDurationSec,
                chunksDownloadComplete = jobState.isChunkDownloadComplete,
            )
        }
    }

    // Restore saved video-podcast resume checkpoint once per media item (with 2s auto-rewind)
    LaunchedEffect(playerState.isInitialized, playbackKey, playerState.durationSec, initialSeekPositionMs) {
        if (playerState.isInitialized &&
            initialSeekPositionMs >= 2_000L &&
            playerState.durationSec > 5.0 &&
            appliedInitialSeekKey != playbackKey
        ) {
            appliedInitialSeekKey = playbackKey
            val targetSec = ((initialSeekPositionMs - 2_000L).coerceAtLeast(0L) / 1000.0)
                .coerceAtMost(maxOf(0.0, playerState.durationSec - 3.0))
            if (targetSec >= 0.5) {
                controller.seekAbsolute(targetSec)
            }
        }
    }

    // Periodic 15-second resume checkpoint while actively playing
    LaunchedEffect(playerState.isInitialized, playerState.isPaused, playbackKey) {
        if (!playerState.isInitialized || playerState.isPaused) return@LaunchedEffect
        while (true) {
            delay(15_000L)
            val posMs = (latestPositionSec * 1000.0).toLong()
            val durMs = (latestDurationSec * 1000.0).toLong()
            if (posMs >= 2_000L) {
                latestOnSaveResume(posMs, durMs)
            }
        }
    }

    // Attach/reload English + Original subtitles cleanly
    LaunchedEffect(
        playerState.isInitialized,
        liveSrtRevision,
        jobState.cueCount,
        jobState.origCueCount,
        jobState.liveSrtPath,
        jobState.liveOrigSrtPath,
    ) {
        if (playerState.isInitialized && (jobState.cueCount > 0 || jobState.origCueCount > 0)) {
            controller.syncLiveSubtitles(
                enSrtPath = jobState.liveSrtPath,
                enCueCount = jobState.cueCount,
                origSrtPath = jobState.liveOrigSrtPath,
                origCueCount = jobState.origCueCount,
                origLangCode = jobState.detectedOrigLang,
            )
        }
    }

    // Live subtitle timing & style updates (apply directly to libmpv without reloading video)
    LaunchedEffect(playerState.isInitialized, subtitleDelaySec) {
        if (playerState.isInitialized) {
            controller.setUserSubtitleDelay(subtitleDelaySec)
        }
    }
    LaunchedEffect(playerState.isInitialized, subtitleFontSize) {
        if (playerState.isInitialized) {
            controller.setSubtitleFontSize(subtitleFontSize)
        }
    }
    LaunchedEffect(playerState.isInitialized, subtitleBorderSize, subtitleBoxEnabled) {
        if (playerState.isInitialized) {
            controller.setSubtitleStyle(subtitleBorderSize, subtitleBoxEnabled)
        }
    }

    // Auto-hide controls after 3.5s (stay visible while CC settings drawer is open)
    LaunchedEffect(controlsVisible, playerState.isPaused, isScrubbing, showSubSettingsPanel) {
        if (controlsVisible && !playerState.isPaused && !isScrubbing && !showSubSettingsPanel) {
            delay(3500L)
            controlsVisible = false
        }
    }

    // Clear brightness/volume gesture HUD
    LaunchedEffect(gestureHudLabel) {
        if (gestureHudLabel != null) {
            delay(1100L)
            gestureHudLabel = null
        }
    }

    // Clear double-tap seek indicator
    LaunchedEffect(doubleTapFeedbackLabel) {
        if (doubleTapFeedbackLabel != null) {
            delay(750L)
            doubleTapFeedbackLabel = null
        }
    }

    // Resolve the playable source for scrub frame thumbnail extraction (full file/URI or matching chunk)
    val previewSourceForTarget: Pair<String?, Double> = remember(
        jobState.playableVideoSource,
        jobState.playableChunks,
        scrubValueSec,
        isScrubbing,
    ) {
        val direct = jobState.playableVideoSource?.takeIf { it.isNotBlank() }
        if (direct != null) {
            direct to scrubValueSec.toDouble()
        } else {
            val target = scrubValueSec.toDouble()
            val chunk = jobState.playableChunks.firstOrNull { target in it.startSec..it.endSec }
                ?: jobState.playableChunks.lastOrNull()
            if (chunk != null) {
                chunk.path to (target - chunk.startSec).coerceAtLeast(0.0)
            } else {
                null to target
            }
        }
    }

    val previewBucketSec = remember(scrubValueSec, latestDurationSec, isScrubbing) {
        if (!isScrubbing) -1L
        else ScrubPreviewMath.quantizePreviewBucketSec(scrubValueSec.toDouble(), latestDurationSec)
    }

    // Live throttled frame preview extraction during horizontal swipe OR bottom seek bar drag
    LaunchedEffect(isScrubbing, previewBucketSec, previewSourceForTarget.first, jobState.activeIsAudioOnly) {
        if (!isScrubbing || jobState.activeIsAudioOnly) {
            scrubPreviewLoading = false
            return@LaunchedEffect
        }
        val (src, localTargetSec) = previewSourceForTarget
        if (src.isNullOrBlank()) {
            scrubPreviewBitmap = null
            scrubPreviewLoading = false
            return@LaunchedEffect
        }
        // Serve immediately from LRU cache if present
        val cached = framePreviewExtractor.getCachedFrameNear(src, localTargetSec, latestDurationSec)
        if (cached != null) {
            scrubPreviewBitmap = cached.asImageBitmap()
            scrubPreviewLoading = false
            return@LaunchedEffect
        }
        scrubPreviewLoading = true
        // Tiny debounce so rapid dragging skips intermediate frames smoothly
        delay(55L)
        val bmp = framePreviewExtractor.getFrameAt(
            source = src,
            positionSec = localTargetSec,
            durationSec = latestDurationSec,
        )
        if (bmp != null && !bmp.isRecycled) {
            scrubPreviewBitmap = bmp.asImageBitmap()
        }
        scrubPreviewLoading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // Native libmpv rendering SurfaceView
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    holder.addCallback(object : SurfaceHolder.Callback {
                        private var deferredAttachRunnable: Runnable? = null

                        private fun attachNowIfValid(holder: SurfaceHolder, w: Int, h: Int) {
                            deferredAttachRunnable?.let { removeCallbacks(it) }
                            deferredAttachRunnable = null
                            if (holder.surface?.isValid == true && w > 0 && h > 0) {
                                controller.attachSurface(holder.surface, w, h)
                            }
                        }

                        override fun surfaceCreated(holder: SurfaceHolder) {
                            val w = if (width > 0) width else holder.surfaceFrame.width()
                            val h = if (height > 0) height else holder.surfaceFrame.height()
                            // In landscape mode wait briefly for w >= h before initializing VO
                            // so libmpv never tears/recreates GL textures during portrait -> landscape transition.
                            if (w > 0 && h > 0 && (w >= h || !latestIsLandscapeMode)) {
                                attachNowIfValid(holder, w, h)
                            } else {
                                val fallback = Runnable {
                                    val fw = if (width > 0) width else holder.surfaceFrame.width()
                                    val fh = if (height > 0) height else holder.surfaceFrame.height()
                                    attachNowIfValid(holder, fw, fh)
                                }
                                deferredAttachRunnable = fallback
                                postDelayed(fallback, 350L)
                            }
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int,
                        ) {
                            if (width > 0 && height > 0 && (width >= height || !latestIsLandscapeMode) && deferredAttachRunnable != null) {
                                attachNowIfValid(holder, width, height)
                            } else {
                                controller.updateSurfaceSize(width, height)
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            deferredAttachRunnable?.let { removeCallbacks(it) }
                            deferredAttachRunnable = null
                            controller.detachSurface()
                        }
                    })
                }
            },
        )

        // Audio-Only Music Track Cover Art View
        if (jobState.activeIsAudioOnly) {
            val coverBitmap = rememberCachedImageBitmap(jobState.activeCoverArtPath, maxSizePx = 512)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF111827), Color(0xFF070B12)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Surface(
                        color = Color(0xFF1E293B),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.5.dp, SubcolabColors.CinemaSkyBlue.copy(alpha = 0.45f)),
                        modifier = Modifier.size(if (isInPictureInPicture) 110.dp else 210.dp),
                    ) {
                        if (coverBitmap != null) {
                            Image(
                                bitmap = coverBitmap!!,
                                contentDescription = jobState.titleSlug.replace('_', ' '),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = SubcolabColors.CinemaSkyBlue,
                                    modifier = Modifier.size(if (isInPictureInPicture) 44.dp else 72.dp),
                                )
                            }
                        }
                    }

                    if (!isInPictureInPicture) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = jobState.titleSlug.replace('_', ' '),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!jobState.activeArtist.isNullOrBlank()) {
                                Text(
                                    text = jobState.activeArtist.orEmpty(),
                                    color = Color(0xFF94A3B8),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                color = SubcolabColors.CinemaSkyBlue.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = "Music Track • Audio Only",
                                    color = SubcolabColors.CinemaSkyBlue,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Unified gesture capture layer:
        // - Single tap: toggle HUD
        // - Double tap left/right: seek -/+ seekStepSec
        // - Horizontal swipe/slide anywhere: scrub forward/backward with live video frame preview
        // - Vertical swipe left/right: brightness (left) / volume (right)
        if (!isInPictureInPicture) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(seekStepDouble) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                val isBack = offset.x < size.width / 2f
                                val dur = latestDurationSec
                                val rawTarget = if (isBack) {
                                    (latestPositionSec - seekStepDouble).coerceAtLeast(0.0)
                                } else {
                                    val candidate = latestPositionSec + seekStepDouble
                                    if (dur > 0.0) candidate.coerceAtMost(dur) else candidate
                                }
                                controller.seekAbsolute(rawTarget)
                                doubleTapFeedbackLabel = if (isBack) "« -${seekStepSec}s" else "+${seekStepSec}s »"
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startX = down.position.x
                            val startY = down.position.y
                            var lockedMode = 0 // 0=undecided, 1=horizontal scrub, 2=vertical brightness/vol
                            var totalDx = 0f
                            var verticalVolumeAccum = 0f
                            var startPosSec = latestPositionSec
                            var gestureDurationSec = latestDurationSec

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break

                                if (!change.pressed) {
                                    if (lockedMode == 1) {
                                        val commitSec = scrubValueSec.toDouble()
                                        isHorizontalScrubbing = false
                                        isScrubbing = false
                                        controller.seekAbsolute(commitSec)
                                    }
                                    break
                                }

                                val delta = change.positionChange()
                                if (lockedMode == 0) {
                                    val cumDx = change.position.x - startX
                                    val cumDy = change.position.y - startY
                                    if (abs(cumDx) > touchSlop || abs(cumDy) > touchSlop) {
                                        if (abs(cumDx) >= abs(cumDy) * 1.1f && latestDurationSec > 0.5) {
                                            lockedMode = 1
                                            startPosSec = latestPositionSec
                                            gestureDurationSec = latestDurationSec
                                            totalDx = cumDx
                                            scrubOriginSec = startPosSec
                                            isHorizontalScrubbing = true
                                            isScrubbing = true
                                            val target = ScrubPreviewMath.computeHorizontalScrubTargetSec(
                                                startSec = startPosSec,
                                                totalDragPx = totalDx,
                                                surfaceWidthPx = size.width.coerceAtLeast(320).toFloat(),
                                                durationSec = gestureDurationSec,
                                            )
                                            scrubValueSec = target.toFloat()
                                            change.consume()
                                        } else {
                                            lockedMode = 2
                                            change.consume()
                                        }
                                    }
                                } else if (lockedMode == 1) {
                                    totalDx += delta.x
                                    change.consume()
                                    val target = ScrubPreviewMath.computeHorizontalScrubTargetSec(
                                        startSec = startPosSec,
                                        totalDragPx = totalDx,
                                        surfaceWidthPx = size.width.coerceAtLeast(320).toFloat(),
                                        durationSec = gestureDurationSec,
                                    )
                                    scrubValueSec = target.toFloat()
                                } else if (lockedMode == 2) {
                                    change.consume()
                                    val isLeftHalf = startX < size.width / 2f
                                    val deltaRatio = -delta.y / (size.height.coerceAtLeast(400).toFloat() * 0.7f)
                                    if (isLeftHalf) {
                                        val win = activity?.window
                                        if (win != null) {
                                            runCatching {
                                                val lp = win.attributes
                                                val current = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                                val updated = (current + deltaRatio).coerceIn(0.05f, 1.0f)
                                                lp.screenBrightness = updated
                                                win.attributes = lp
                                                gestureHudIsBrightness = true
                                                gestureHudLabel = "${(updated * 100).toInt()}%"
                                            }
                                        }
                                    } else {
                                        runCatching {
                                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                            verticalVolumeAccum += deltaRatio * maxVol
                                            val wholeSteps = verticalVolumeAccum.toInt()
                                            if (wholeSteps != 0) {
                                                verticalVolumeAccum -= wholeSteps
                                                val nextVol = (currentVol + wholeSteps).coerceIn(0, maxVol)
                                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                                gestureHudIsBrightness = false
                                                gestureHudLabel = "${(nextVol * 100 / maxVol)}%"
                                            } else {
                                                gestureHudIsBrightness = false
                                                gestureHudLabel = "${(currentVol * 100 / maxVol)}%"
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
            )
        }

        // Live Scrub Frame Preview Card (shown during BOTH horizontal swipe AND bottom seek bar drag)
        AnimatedVisibility(
            visible = isScrubbing && !isInPictureInPicture && latestDurationSec > 0.0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (isHorizontalScrubbing && !controlsVisible) Alignment.Center else Alignment.BottomCenter)
                .padding(
                    bottom = if (isHorizontalScrubbing && !controlsVisible) 0.dp else 108.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
        ) {
            val previewDuration = latestDurationSec.coerceAtLeast(1.0)
            val previewTarget = scrubValueSec.toDouble().coerceIn(0.0, previewDuration)
            val previewDelta = previewTarget - scrubOriginSec
            val deltaLabel = ScrubPreviewMath.formatScrubDeltaSec(previewDelta)
            val progressFraction = (previewTarget / previewDuration).toFloat().coerceIn(0f, 1f)

            Surface(
                color = Color(0xEB0B0F17),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.2.dp, SubcolabColors.CinemaSubtitleYellow.copy(alpha = 0.72f)),
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier
                        .width(220.dp)
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!jobState.activeIsAudioOnly) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF111827)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = scrubPreviewBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "Scrub frame preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Movie,
                                        contentDescription = null,
                                        tint = SubcolabColors.CinemaSubtitleYellow.copy(alpha = 0.65f),
                                        modifier = Modifier.size(26.dp),
                                    )
                                    Text(
                                        text = if (scrubPreviewLoading) "Loading frame..." else "Seeking preview",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                            if (scrubPreviewLoading && bmp != null) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(14.dp),
                                    color = SubcolabColors.CinemaSubtitleYellow,
                                    strokeWidth = 2.dp,
                                )
                            }
                            Surface(
                                color = Color(0xCC000000),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp),
                            ) {
                                Text(
                                    text = deltaLabel,
                                    color = if (previewDelta >= 0.0) SubcolabColors.CinemaSkyBlue else SubcolabColors.CinemaSubtitleYellow,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatMmSs(previewTarget),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (jobState.activeIsAudioOnly) {
                            Text(
                                text = deltaLabel,
                                color = if (previewDelta >= 0.0) SubcolabColors.CinemaSkyBlue else SubcolabColors.CinemaSubtitleYellow,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = formatMmSs(previewDuration),
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                        )
                    }

                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = SubcolabColors.CinemaSubtitleYellow,
                        trackColor = Color(0x44FFFFFF),
                    )
                }
            }
        }

        // Double-Tap Seek Feedback Badge
        AnimatedVisibility(
            visible = doubleTapFeedbackLabel != null && !isScrubbing && !isInPictureInPicture,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                color = Color(0xCC0B0F17),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SubcolabColors.CinemaSubtitleYellow.copy(alpha = 0.5f)),
            ) {
                Text(
                    text = doubleTapFeedbackLabel.orEmpty(),
                    color = SubcolabColors.CinemaSubtitleYellow,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }

        // Brightness / Volume Gesture OSD
        AnimatedVisibility(
            visible = gestureHudLabel != null && !isScrubbing && !isInPictureInPicture,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                color = Color(0xCC0B0F17),
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (gestureHudIsBrightness) Icons.Default.Brightness6 else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = SubcolabColors.CinemaSubtitleYellow,
                    )
                    Text(
                        text = gestureHudLabel.orEmpty(),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Loading / next-chunk buffering overlay
        if (playerState.isInitialized &&
            (!playerState.isFileLoaded || !playerState.bufferingMessage.isNullOrBlank()) &&
            playerState.error.isNullOrBlank() &&
            !isInPictureInPicture
        ) {
            Surface(
                color = Color(0xCC0B0F17),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = SubcolabColors.CinemaSubtitleYellow,
                        strokeWidth = 2.5.dp,
                    )
                    Text(
                        text = playerState.bufferingMessage ?: "Opening video...",
                        color = Color.White,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        // Player Error Overlay
        if (!playerState.error.isNullOrBlank() && !isInPictureInPicture) {
            Surface(
                color = Color(0xEE131A26),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Player Error",
                        color = SubcolabColors.DangerRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = playerState.error.orEmpty(),
                            color = Color.White,
                            fontSize = 13.sp,
                        )
                    }
                    if (jobState.phase == JobPhase.CANCELLED) {
                        Text(
                            text = "Job was cancelled before playback started. Tap Retry to re-resolve the live stream.",
                            color = SubcolabColors.CinemaSkyBlue,
                            fontSize = 12.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !isRetrying,
                            onClick = {
                                coroutineScope.launch {
                                    isRetrying = true
                                    val refreshed = runCatching { onRetryStream() }.getOrNull()
                                    if (refreshed != null) {
                                        controller.reloadMediaSource(refreshed.first, refreshed.second)
                                    } else {
                                        controller.retryLoad()
                                    }
                                    isRetrying = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.CinemaSubtitleYellow,
                                contentColor = Color(0xFF1A1200),
                            ),
                        ) {
                            Text(if (isRetrying) "Retrying..." else "Retry", fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = onOpenDebugLogs) {
                            Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(16.dp), tint = SubcolabColors.CinemaSkyBlue)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Logs", color = SubcolabColors.CinemaSkyBlue)
                        }
                        TextButton(onClick = onBack) {
                            Text("Back", color = Color.White)
                        }
                    }
                }
            }
        }

        // Player Controls HUD
        AnimatedVisibility(
            visible = controlsVisible && !isInPictureInPicture,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xB3000000),
                                Color.Transparent,
                                Color.Transparent,
                                Color(0xCC000000),
                            ),
                        ),
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = jobState.titleSlug.replace('_', ' '),
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                        )
                        val baseTrackLabel = when {
                            jobState.activeIsAudioOnly && jobState.cueCount == 0 && jobState.origCueCount == 0 ->
                                jobState.activeArtist?.takeIf { it.isNotBlank() }?.let { "$it • Music Track" }
                                    ?: "Music Track • Audio Only"
                            playerState.activeSubtitleTrack == "orig" ->
                                "${(playerState.origLangCode ?: "ORIG").uppercase()} subtitles (${jobState.origCueCount} cues)"
                            playerState.activeSubtitleTrack == "off" -> "Subtitles OFF"
                            else -> "EN subtitles (${jobState.cueCount} cues)"
                        }
                        val streamSuffix = when {
                            jobState.isLiveStreaming -> " • Live Stream"
                            jobState.isStitching -> " • Stitching MP4"
                            jobState.playableChunks.isNotEmpty() && jobState.playableVideoSource == null ->
                                " • ${jobState.playableChunks.size} chunks"
                            else -> ""
                        }
                        val trackLabel = baseTrackLabel + streamSuffix
                        Text(
                            text = trackLabel,
                            color = if (jobState.activeIsAudioOnly && jobState.cueCount == 0) {
                                SubcolabColors.CinemaSkyBlue
                            } else if (playerState.activeSubtitleTrack == "off") {
                                Color(0xFFCBD5E1)
                            } else if (playerState.activeSubtitleTrack == "orig") {
                                SubcolabColors.CinemaSkyBlue
                            } else {
                                SubcolabColors.CinemaSubtitleYellow
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                    TextButton(onClick = { controller.cycleSubtitles() }) {
                        Icon(
                            imageVector = if (playerState.subtitlesEnabled) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionDisabled,
                            contentDescription = "Cycle Subtitles (EN / Orig / Off)",
                            tint = when (playerState.activeSubtitleTrack) {
                                "orig" -> SubcolabColors.CinemaSkyBlue
                                "off" -> Color.White
                                else -> SubcolabColors.CinemaSubtitleYellow
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = when (playerState.activeSubtitleTrack) {
                                "orig" -> (playerState.origLangCode ?: "ORIG").uppercase()
                                "off" -> "OFF"
                                else -> "EN"
                            },
                            color = when (playerState.activeSubtitleTrack) {
                                "orig" -> SubcolabColors.CinemaSkyBlue
                                "off" -> Color.White
                                else -> SubcolabColors.CinemaSubtitleYellow
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                    IconButton(
                        onClick = { showSubSettingsPanel = !showSubSettingsPanel },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Subtitle Timing & Style",
                            tint = if (showSubSettingsPanel) SubcolabColors.CinemaSubtitleYellow else Color.White,
                        )
                    }
                    IconButton(
                        onClick = { isLandscapeMode = !isLandscapeMode },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = if (isLandscapeMode) {
                                Icons.Default.StayCurrentPortrait
                            } else {
                                Icons.Default.StayCurrentLandscape
                            },
                            contentDescription = if (isLandscapeMode) {
                                "Switch to Vertical"
                            } else {
                                "Switch to Horizontal"
                            },
                            tint = Color.White,
                        )
                    }
                    IconButton(
                        onClick = onEnterPip,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureInPictureAlt,
                            contentDescription = "Picture in Picture",
                            tint = Color.White,
                        )
                    }
                    IconButton(
                        onClick = { isFullscreen = !isFullscreen },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = if (isFullscreen) "Exit Fullscreen" else "Enter Fullscreen",
                            tint = Color.White,
                        )
                    }
                }

                // Live Subtitle Timing & Style Panel
                if (showSubSettingsPanel) {
                    Surface(
                        color = Color(0xEE131A26),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SubcolabColors.CinemaSubtitleYellow.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 60.dp, end = 12.dp)
                            .widthIn(min = 270.dp, max = 320.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(14.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Subtitle Sync & Style",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                )
                                IconButton(
                                    onClick = { showSubSettingsPanel = false },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close subtitle settings",
                                        tint = Color(0xFFCBD5E1),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            // Subtitle Delay (-0.5s / Reset / +0.5s)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val delayLabel = if (kotlin.math.abs(subtitleDelaySec) < 0.05f) {
                                    "0.0s"
                                } else {
                                    String.format(Locale.US, "%+.1fs", subtitleDelaySec)
                                }
                                Text(
                                    text = "Timing Delay ($delayLabel)",
                                    color = SubcolabColors.CinemaSubtitleYellow,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val next = ((subtitleDelaySec - 0.5f) * 2f).roundToInt() / 2f
                                            onUpdateSubtitleDelay(next.coerceIn(-15f, 15f))
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                        border = BorderStroke(1.dp, Color(0x55FFFFFF)),
                                    ) {
                                        Text("-0.5s", color = Color.White, fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { onUpdateSubtitleDelay(0f) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                        border = BorderStroke(1.dp, SubcolabColors.CinemaSkyBlue.copy(alpha = 0.6f)),
                                    ) {
                                        Text("Reset", color = SubcolabColors.CinemaSkyBlue, fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val next = ((subtitleDelaySec + 0.5f) * 2f).roundToInt() / 2f
                                            onUpdateSubtitleDelay(next.coerceIn(-15f, 15f))
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                        border = BorderStroke(1.dp, Color(0x55FFFFFF)),
                                    ) {
                                        Text("+0.5s", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }

                            // Font Size Slider
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Font Size", color = Color.White, fontSize = 12.sp)
                                    Text(
                                        text = "${subtitleFontSize}px",
                                        color = SubcolabColors.CinemaSubtitleYellow,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Slider(
                                    value = subtitleFontSize.toFloat().coerceIn(28f, 72f),
                                    onValueChange = { onUpdateSubtitleFontSize(it.roundToInt().coerceIn(28, 72)) },
                                    valueRange = 28f..72f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = SubcolabColors.CinemaSubtitleYellow,
                                        activeTrackColor = SubcolabColors.CinemaSubtitleYellow,
                                        inactiveTrackColor = Color(0x44FFFFFF),
                                    ),
                                )
                            }

                            // Border & Dark Box Style
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        selected = !subtitleBoxEnabled,
                                        onClick = { onUpdateSubtitleStyle(subtitleBorderSize, false) },
                                        label = { Text("Outline", fontSize = 12.sp) },
                                        modifier = Modifier.weight(1f),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SubcolabColors.SubtitleYellowDark,
                                            selectedLabelColor = SubcolabColors.CinemaSubtitleYellow,
                                            containerColor = Color(0xFF1F2937),
                                            labelColor = Color.White,
                                        ),
                                    )
                                    FilterChip(
                                        selected = subtitleBoxEnabled,
                                        onClick = { onUpdateSubtitleStyle(subtitleBorderSize, true) },
                                        label = { Text("Dark Box", fontSize = 12.sp) },
                                        modifier = Modifier.weight(1f),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SubcolabColors.SubtitleYellowDark,
                                            selectedLabelColor = SubcolabColors.CinemaSubtitleYellow,
                                            containerColor = Color(0xFF1F2937),
                                            labelColor = Color.White,
                                        ),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Outline Width", color = Color.White, fontSize = 12.sp)
                                    Text(
                                        text = "${subtitleBorderSize}px",
                                        color = SubcolabColors.CinemaSkyBlue,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Slider(
                                    value = subtitleBorderSize.toFloat().coerceIn(0f, 6f),
                                    onValueChange = { onUpdateSubtitleStyle(it.roundToInt().coerceIn(0, 6), subtitleBoxEnabled) },
                                    valueRange = 0f..6f,
                                    steps = 5,
                                    colors = SliderDefaults.colors(
                                        thumbColor = SubcolabColors.CinemaSkyBlue,
                                        activeTrackColor = SubcolabColors.CinemaSkyBlue,
                                        inactiveTrackColor = Color(0x44FFFFFF),
                                    ),
                                )
                            }
                        }
                    }
                }

                // Center Transport Buttons
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            controller.seekAbsolute((playerState.positionSec - seekStepDouble).coerceAtLeast(0.0))
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .background(Color(0x66000000), CircleShape),
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Back ${seekStepSec}s", tint = Color.White)
                    }

                    IconButton(
                        onClick = { controller.togglePlayPause() },
                        modifier = Modifier
                            .size(68.dp)
                            .background(SubcolabColors.CinemaSubtitleYellow, CircleShape),
                    ) {
                        Icon(
                            imageVector = if (playerState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = "Play or Pause",
                            tint = Color(0xFF1A1200),
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    IconButton(
                        onClick = { controller.seekAbsolute(playerState.positionSec + seekStepDouble) },
                        modifier = Modifier
                            .size(52.dp)
                            .background(Color(0x66000000), CircleShape),
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward ${seekStepSec}s", tint = Color.White)
                    }
                }

                // Bottom Seek Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    val duration = playerState.durationSec.coerceAtLeast(1.0).toFloat()
                    val current = if (isScrubbing) scrubValueSec else playerState.positionSec.toFloat().coerceIn(0f, duration)

                    Slider(
                        value = current,
                        onValueChange = { next ->
                            if (!isScrubbing) {
                                scrubOriginSec = playerState.positionSec
                            }
                            isHorizontalScrubbing = false
                            isScrubbing = true
                            scrubValueSec = next
                        },
                        onValueChangeFinished = {
                            isScrubbing = false
                            isHorizontalScrubbing = false
                            controller.seekAbsolute(scrubValueSec.toDouble())
                        },
                        valueRange = 0f..duration,
                        colors = SliderDefaults.colors(
                            thumbColor = SubcolabColors.CinemaSubtitleYellow,
                            activeTrackColor = SubcolabColors.CinemaSubtitleYellow,
                            inactiveTrackColor = Color(0x55FFFFFF),
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatMmSs(current.toDouble()),
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                        Text(
                            text = formatMmSs(playerState.durationSec),
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }

        // Non-interrupting Floating Banner for Ready Queued Videos ("Watch Now" / "Cancel Job")
        val nextReadyOffer = readyQueuedOffers.firstOrNull()
        if (nextReadyOffer != null && !isInPictureInPicture) {
            Surface(
                color = Color(0xEE131A26),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SubcolabColors.CinemaSubtitleYellow.copy(alpha = 0.7f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = if (controlsVisible) 66.dp else 12.dp, start = 14.dp, end = 14.dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Next video ready to watch",
                            color = SubcolabColors.CinemaSubtitleYellow,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                        Text(
                            text = "${nextReadyOffer.titleSlug.replace('_', ' ')} (${nextReadyOffer.cueCount} cues)",
                            color = Color.White,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { onCancelQueuedOffer(nextReadyOffer.queueId) },
                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Cancel Job", color = Color(0xFFFCA5A5), fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                    }
                    Button(
                        onClick = { onSwitchToQueuedOffer(nextReadyOffer.queueId) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SagePrimary,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Watch Now", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun formatMmSs(seconds: Double): String {
    val total = maxOf(0, seconds.toInt())
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
