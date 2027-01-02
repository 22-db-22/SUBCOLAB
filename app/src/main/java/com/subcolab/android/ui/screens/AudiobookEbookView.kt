package com.subcolab.android.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.subcolab.android.R
import com.subcolab.android.media.BoundedPdfRendererSession
import com.subcolab.android.media.EbookReaderEngine
import com.subcolab.android.media.EpubMetadata
import com.subcolab.android.model.ActiveSyncResolution
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookSyncJobState
import com.subcolab.android.model.AudiobookSyncMap
import com.subcolab.android.model.EbookChapterContent
import com.subcolab.android.model.EbookDockTab
import com.subcolab.android.model.EbookFormat
import com.subcolab.android.model.EbookPdfViewMode
import com.subcolab.android.model.EbookSentenceItem
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.EbookTheme
import com.subcolab.android.model.PdfNormalizedBox
import com.subcolab.android.model.SyncMapEntry
import com.subcolab.android.model.SyncReaderMode
import com.subcolab.android.model.TranscriptFontFamily
import com.subcolab.android.ui.theme.SubcolabColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "eBook" }
        ?: "eBook"
}

@Composable
private fun rememberReaderFontFamily(family: TranscriptFontFamily): FontFamily {
    return remember(family) {
        when (family) {
            TranscriptFontFamily.SANS -> FontFamily(Font(R.font.transcript_sans))
            TranscriptFontFamily.SERIF -> FontFamily(Font(R.font.transcript_serif))
            TranscriptFontFamily.MONO -> FontFamily(Font(R.font.transcript_mono))
            TranscriptFontFamily.SYSTEM -> FontFamily.Default
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AudiobookEbookView(
    book: AudiobookEntry,
    isPlaying: Boolean,
    livePositionMsFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    accentColor: Color,
    syncJobState: AudiobookSyncJobState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onAttachEbook: (uriString: String, format: EbookFormat, displayName: String) -> Unit,
    onRemoveEbook: () -> Unit,
    onUpdateBook: ((AudiobookEntry) -> AudiobookEntry) -> Unit,
    onStartColabSync: () -> Unit,
    onCancelColabSync: () -> Unit,
    onStartQuickColabSync: (startMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    globalKeepScreenAwake: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val livePosMs = livePositionMsFlow?.collectAsState()?.value ?: fallbackPositionMs

    val theme = book.ebookTheme
    val bgColor = Color(theme.backgroundArgb)
    val textColor = Color(theme.textArgb)
    val secondaryColor = Color(theme.secondaryTextArgb)
    val highlightColor = Color(theme.highlightArgb)
    val surfaceColor = Color(theme.surfaceArgb)
    val dockSurfaceColor = remember(theme) { surfaceColor.copy(alpha = 0.99f) }
    val fontFamily = rememberReaderFontFamily(book.ebookFontFamily)

    // v3.1.1: Persistent toggleable dock (NO floating "Controls" pill, NO 2-second auto-hide!).
    var controlsVisible by remember { mutableStateOf(false) }
    var activeDockTab by remember { mutableStateOf(EbookDockTab.READ) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var showResyncConfirm by remember { mutableStateOf(false) }
    var pendingQuickResync by remember { mutableStateOf(false) }
    var autoScrollActive by remember { mutableStateOf(false) }
    var autoFlipActive by remember { mutableStateOf(false) }

    // Track whether the user manually scrolled away from the synced live line (shows clean "Live" pill).
    var followLive by remember { mutableStateOf(true) }
    var liveSnapNonce by remember { mutableIntStateOf(0) }
    var lastObservedPosMs by remember { mutableLongStateOf(livePosMs) }

    // Automatically re-follow live when user jumps/scrubs audio (e.g. ±10s, ±1m, ±5m, or scrubber).
    LaunchedEffect(livePosMs) {
        if (abs(livePosMs - lastObservedPosMs) > 2_500L) {
            followLive = true
            liveSnapNonce++
        }
        lastObservedPosMs = livePosMs
    }

    // Pause auto-scroll/flip whenever playback pauses.
    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            autoScrollActive = false
            autoFlipActive = false
        }
    }

    // Strict FLAG_KEEP_SCREEN_ON guard: ON while Auto-Scroll/Auto-Flip is actively running & playing
    // OR while the global top-bar Awake toggle is ON (matches PlayerScreen.kt).
    val keepScreenOn = EbookSyncHelpers.shouldKeepScreenOn(
        isAutoScrollRunning = autoScrollActive,
        isAutoFlipRunning = autoFlipActive,
        isReaderVisible = true,
        isPlaying = isPlaying,
    )
    DisposableEffect(keepScreenOn, globalKeepScreenAwake, context) {
        val window = context.findActivity()?.window
        if (keepScreenOn || globalKeepScreenAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else if (
            EbookSyncHelpers.shouldClearKeepScreenOnFlag(
                localKeepScreenOn = keepScreenOn,
                globalKeepScreenAwake = globalKeepScreenAwake,
            )
        ) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (
                EbookSyncHelpers.shouldClearKeepScreenOnFlag(
                    localKeepScreenOn = false,
                    globalKeepScreenAwake = globalKeepScreenAwake,
                )
            ) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Load permanent sync_map.json if present.
    var syncMap by remember(book.syncMapPath) { mutableStateOf<AudiobookSyncMap?>(null) }
    LaunchedEffect(book.syncMapPath) {
        val path = book.syncMapPath
        syncMap = if (!path.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                val f = File(path)
                if (f.exists() && f.isFile) {
                    EbookSyncHelpers.parseSyncMapJson(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")).getOrNull()
                } else null
            }
        } else null
    }

    val activeSyncResolution = remember(syncMap, livePosMs, book.syncOffsetMs) {
        EbookSyncHelpers.resolveActiveSyncEntry(syncMap, livePosMs, book.syncOffsetMs)
    }
    val activeSyncEntry: SyncMapEntry? = (activeSyncResolution as? ActiveSyncResolution.Matched)?.entry
    val (syncByChapterAndSentence, syncBySentenceIndex) = remember(syncMap) {
        EbookSyncHelpers.buildSyncMapLookupIndex(syncMap)
    }
    val isTranscriptOnlyMap = syncMap?.isEffectivelyTranscriptOnly == true
    var readerMode by remember(book.id, book.hasAttachedEbook) {
        mutableStateOf(if (!book.hasAttachedEbook) SyncReaderMode.SYNCED_TEXT else SyncReaderMode.EBOOK)
    }
    var autoSelectedModeForPath by remember(book.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(syncMap, book.syncMapPath, book.hasAttachedEbook) {
        val loaded = syncMap ?: return@LaunchedEffect
        val keyPath = book.syncMapPath ?: return@LaunchedEffect
        if (book.hasAttachedEbook && loaded.isEffectivelyTranscriptOnly && autoSelectedModeForPath != keyPath) {
            readerMode = SyncReaderMode.SYNCED_TEXT
            autoSelectedModeForPath = keyPath
        }
    }

    val ebookPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val displayName = queryDisplayName(context, uri)
        val format = EbookReaderEngine.resolveEbookFormat(context, uri, displayName)
        if (format == null) {
            Toast.makeText(context, "Please select an .epub, .pdf, or .txt file.", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        onAttachEbook(uri.toString(), format, displayName)
        controlsVisible = true
    }

    val isBookSyncing = syncJobState.isRunning && syncJobState.activeBookId == book.id
    val hasSyncMapEntries = syncMap?.entries?.isNotEmpty() == true
    val isShowingSyncedText = hasSyncMapEntries && (!book.hasAttachedEbook || readerMode == SyncReaderMode.SYNCED_TEXT)
    var lastLoadedEbookSentenceCount by remember(book.id) { mutableIntStateOf(0) }

    fun launchQuickSyncNow() {
        val (winStart, winDur) = EbookSyncHelpers.computeQuickSyncWindow(
            currentPosMs = livePosMs,
            totalDurationMs = book.resolvedTotalDurationMs,
        )
        onStartQuickColabSync(winStart, winDur)
    }

    fun requestSyncWithResyncGuard(isQuick: Boolean = false) {
        if (isBookSyncing) return
        if (EbookSyncHelpers.shouldPromptResync(book.syncMapPath) || hasSyncMapEntries) {
            pendingQuickResync = isQuick
            showResyncConfirm = true
        } else if (isQuick) {
            launchQuickSyncNow()
        } else {
            onStartColabSync()
        }
    }

    // Pause Auto-Scroll and mark user scrolled away from Live immediately on manual touch/drag.
    val touchGuardConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    autoScrollActive = false
                    followLive = false
                }
                return Offset.Zero
            }
        }
    }

    var isLiveOffscreen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(1.dp, if (theme.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(16.dp)),
    ) {
        // Opaque sync progress bar pinned ABOVE the reading column (NEVER floating over book text!).
        if (isBookSyncing) {
            Surface(
                color = Color(0xFF14171D),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = accentColor, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Text(
                            text = syncJobState.statusText.ifBlank { "Syncing on Colab T4…" },
                            color = SubcolabColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onCancelColabSync,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) {
                            Text("Cancel", color = SubcolabColors.DangerRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { syncJobState.progressFraction.coerceIn(0f, 1f) },
                        color = accentColor,
                        trackColor = SubcolabColors.BorderSubtle,
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                    if (syncJobState.scannedPdfFallback) {
                        Text(
                            text = "Scanned PDF detected — automatically switched to Whisper Turbo.",
                            color = accentColor,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }

        // Unmatched intro banner pinned cleanly above the reading column (0 GPU).
        if (activeSyncResolution is ActiveSyncResolution.UnmatchedIntro && !isBookSyncing) {
            Surface(
                color = dockSurfaceColor,
                border = BorderStroke(0.5.dp, accentColor.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Intro / unmatched audio — sync starts shortly",
                        color = textColor,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            followLive = true
                            liveSnapNonce++
                            onSeekTo((activeSyncResolution.firstMatchedAudioMs - book.syncOffsetMs).coerceAtLeast(0L))
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("Jump to Sync Start", color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Compact eBook | Synced Text toggle when an attached eBook has a saved sync map.
        if (book.hasAttachedEbook && hasSyncMapEntries && !isBookSyncing) {
            Surface(
                color = dockSurfaceColor,
                border = BorderStroke(0.5.dp, secondaryColor.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SyncReaderMode.entries.forEach { mode ->
                        val selected = readerMode == mode
                        Surface(
                            onClick = {
                                readerMode = mode
                                followLive = true
                                liveSnapNonce++
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) accentColor.copy(alpha = 0.22f) else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (selected) accentColor else secondaryColor.copy(alpha = 0.3f),
                            ),
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) accentColor else textColor,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (isTranscriptOnlyMap) "Whisper transcript" else "MMS_FA linked",
                        color = secondaryColor,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Main reading viewport
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (!book.hasAttachedEbook && !hasSyncMapEntries) {
                isLiveOffscreen = false
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.9f),
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Follow Along with eBook",
                        color = textColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Attach a local .epub, .pdf, or .txt file from your device, or generate an audio-only Whisper Turbo transcript on Colab T4.",
                        color = secondaryColor,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = {
                            ebookPicker.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "application/octet-stream"))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = SubcolabColors.Obsidian),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add eBook from Device", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { requestSyncWithResyncGuard() },
                        enabled = !isBookSyncing,
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = accentColor, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync Audio Only (Whisper Turbo)", color = accentColor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (book.ebookFormat == EbookFormat.PDF && book.hasAttachedEbook && !isShowingSyncedText) {
                val pdfUri = remember(book.ebookUriString) { runCatching { Uri.parse(book.ebookUriString) }.getOrNull() }
                var pdfSession by remember(pdfUri) { mutableStateOf<BoundedPdfRendererSession?>(null) }
                var pdfError by remember(pdfUri) { mutableStateOf<String?>(null) }
                var pdfLoading by remember(pdfUri) { mutableStateOf(true) }

                DisposableEffect(pdfUri, lifecycleOwner) {
                    var activeSession: BoundedPdfRendererSession? = null
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_STOP) {
                            activeSession?.clearCache()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    if (pdfUri != null) {
                        val res = BoundedPdfRendererSession.open(context, pdfUri)
                        activeSession = res.getOrNull()
                        pdfSession = activeSession
                        pdfError = res.exceptionOrNull()?.message
                        pdfLoading = false
                    } else {
                        pdfError = "Invalid PDF URI."
                        pdfLoading = false
                    }
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        activeSession?.close()
                        pdfSession = null
                    }
                }

                val session = pdfSession
                if (pdfLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accentColor, modifier = Modifier.size(28.dp))
                    }
                } else if (session == null || pdfError != null) {
                    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = pdfError ?: "Could not open PDF. Check file permission.",
                            color = SubcolabColors.DangerRed,
                            fontSize = 13.sp,
                        )
                    }
                } else {
                    val screenWidthPx = with(LocalDensity.current) {
                        LocalConfiguration.current.screenWidthDp.dp.toPx().roundToInt().coerceIn(480, 1280)
                    }
                    val nativeColorFilter = remember(theme) { EbookReaderEngine.createPdfThemeColorFilter(theme) }

                    if (book.ebookPdfViewMode == EbookPdfViewMode.PAGE_FLIP) {
                        val pagerState = rememberPagerState(
                            initialPage = book.ebookPageIndex.coerceIn(0, (session.pageCount - 1).coerceAtLeast(0)),
                            pageCount = { session.pageCount },
                        )
                        LaunchedEffect(pagerState.currentPage) {
                            onUpdateBook { it.copy(ebookPageIndex = pagerState.currentPage) }
                            val activeP = activeSyncEntry?.pageIndex
                            isLiveOffscreen = EbookSyncHelpers.shouldShowLivePill(
                                hasSyncEntries = hasSyncMapEntries,
                                activeItemIndex = activeP,
                                firstVisibleIndex = pagerState.currentPage,
                                lastVisibleIndex = pagerState.currentPage,
                            )
                        }
                        LaunchedEffect(activeSyncEntry?.pageIndex, followLive, liveSnapNonce) {
                            val p = activeSyncEntry?.pageIndex ?: return@LaunchedEffect
                            if (followLive && p in 0 until session.pageCount && p != pagerState.currentPage) {
                                pagerState.animateScrollToPage(p)
                            }
                            isLiveOffscreen = EbookSyncHelpers.shouldShowLivePill(
                                hasSyncEntries = hasSyncMapEntries,
                                activeItemIndex = p,
                                firstVisibleIndex = pagerState.currentPage,
                                lastVisibleIndex = pagerState.currentPage,
                            )
                        }
                        LaunchedEffect(autoFlipActive, isPlaying, book.ebookAutoFlipSeconds, pagerState.currentPage) {
                            if (!autoFlipActive || !isPlaying) return@LaunchedEffect
                            delay(book.ebookAutoFlipSeconds.coerceIn(EbookSyncHelpers.MIN_AUTO_FLIP_SECONDS, EbookSyncHelpers.MAX_AUTO_FLIP_SECONDS) * 1000L)
                            if (pagerState.currentPage < session.pageCount - 1) {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            } else {
                                autoFlipActive = false
                            }
                        }
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                                },
                        ) { pageIdx ->
                            PdfPageItem(
                                session = session,
                                pageIndex = pageIdx,
                                targetWidthPx = screenWidthPx,
                                theme = theme,
                                activeBox = activeSyncEntry?.normalizedPdfBox()?.takeIf { it.pageIndex == pageIdx },
                                highlightColor = highlightColor,
                                nativeColorFilter = nativeColorFilter,
                                onReanchorPage = {
                                    val firstOnPage = syncMap?.entries?.firstOrNull { it.pageIndex == pageIdx }
                                    if (firstOnPage != null) {
                                        val nextOffset = EbookSyncHelpers.computeReanchorOffsetMs(firstOnPage.startMs, livePosMs)
                                        onUpdateBook { it.copy(syncOffsetMs = nextOffset) }
                                        followLive = true
                                        Toast.makeText(context, "Re-anchored sync to page ${pageIdx + 1}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                    } else {
                        val listState = rememberLazyListState(
                            initialFirstVisibleItemIndex = book.ebookPageIndex.coerceIn(0, (session.pageCount - 1).coerceAtLeast(0)),
                            initialFirstVisibleItemScrollOffset = book.ebookScrollOffsetPx.coerceAtLeast(0),
                        )
                        LaunchedEffect(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) {
                            onUpdateBook {
                                it.copy(
                                    ebookPageIndex = listState.firstVisibleItemIndex,
                                    ebookScrollOffsetPx = listState.firstVisibleItemScrollOffset,
                                )
                            }
                            val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: listState.firstVisibleItemIndex
                            isLiveOffscreen = EbookSyncHelpers.shouldShowLivePill(
                                hasSyncEntries = hasSyncMapEntries,
                                activeItemIndex = activeSyncEntry?.pageIndex,
                                firstVisibleIndex = listState.firstVisibleItemIndex,
                                lastVisibleIndex = lastVis,
                            )
                        }
                        LaunchedEffect(activeSyncEntry?.pageIndex, followLive, liveSnapNonce) {
                            val p = activeSyncEntry?.pageIndex ?: return@LaunchedEffect
                            if (followLive && p in 0 until session.pageCount && p != listState.firstVisibleItemIndex) {
                                listState.animateScrollToItem(p)
                            }
                            val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: listState.firstVisibleItemIndex
                            isLiveOffscreen = EbookSyncHelpers.shouldShowLivePill(
                                hasSyncEntries = hasSyncMapEntries,
                                activeItemIndex = p,
                                firstVisibleIndex = listState.firstVisibleItemIndex,
                                lastVisibleIndex = lastVis,
                            )
                        }
                        val latestSpeed by rememberUpdatedState(book.ebookAutoScrollSpeedPxPerSec)
                        LaunchedEffect(autoScrollActive, isPlaying) {
                            if (!autoScrollActive || !isPlaying) return@LaunchedEffect
                            var lastNanos = 0L
                            while (isActive && autoScrollActive && isPlaying) {
                                val frameNanos = withFrameNanos { it }
                                if (lastNanos > 0L) {
                                    val dtSec = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                                    val consumed = listState.scrollBy(latestSpeed * dtSec)
                                    if (consumed == 0f && !listState.canScrollForward) {
                                        autoScrollActive = false
                                    }
                                }
                                lastNanos = frameNanos
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(touchGuardConnection)
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                                },
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            items(session.pageCount) { pageIdx ->
                                PdfPageItem(
                                    session = session,
                                    pageIndex = pageIdx,
                                    targetWidthPx = screenWidthPx,
                                    theme = theme,
                                    activeBox = activeSyncEntry?.normalizedPdfBox()?.takeIf { it.pageIndex == pageIdx },
                                    highlightColor = highlightColor,
                                    nativeColorFilter = nativeColorFilter,
                                    onReanchorPage = {
                                        val firstOnPage = syncMap?.entries?.firstOrNull { it.pageIndex == pageIdx }
                                        if (firstOnPage != null) {
                                            val nextOffset = EbookSyncHelpers.computeReanchorOffsetMs(firstOnPage.startMs, livePosMs)
                                            onUpdateBook { it.copy(syncOffsetMs = nextOffset) }
                                            followLive = true
                                            Toast.makeText(context, "Re-anchored sync to page ${pageIdx + 1}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            } else {
                // Native Compose LazyColumn Reader for EPUB (1 chapter in RAM), TXT, or Synced Text transcript
                val ebookUri = remember(book.ebookUriString) { book.ebookUriString?.let { runCatching { Uri.parse(it) }.getOrNull() } }
                var epubMeta by remember(ebookUri, book.ebookFormat) { mutableStateOf<EpubMetadata?>(null) }
                var activeChapter by remember(ebookUri, book.ebookChapterIndex, book.ebookFormat, syncMap, isShowingSyncedText) {
                    mutableStateOf<EbookChapterContent?>(null)
                }
                var textError by remember(ebookUri, isShowingSyncedText) { mutableStateOf<String?>(null) }
                var textLoading by remember(ebookUri, book.ebookChapterIndex, isShowingSyncedText) { mutableStateOf(true) }

                LaunchedEffect(ebookUri, book.ebookFormat, book.ebookChapterIndex, syncMap, isShowingSyncedText) {
                    textLoading = true
                    textError = null
                    if (isShowingSyncedText && hasSyncMapEntries) {
                        val loadedMap = syncMap!!
                        val items = loadedMap.entries.mapIndexed { idx, entry ->
                            EbookSentenceItem(
                                sentenceIndex = entry.sentenceIndex.takeIf { it >= 0 } ?: idx,
                                chapterIndex = entry.chapterIndex,
                                text = entry.text,
                            )
                        }
                        val title = when {
                            loadedMap.scannedPdfFallback -> "Whisper Turbo Transcript (Scanned PDF)"
                            loadedMap.mode == AudiobookSyncMap.MODE_CTC_ALIGNMENT -> "Synced Text (MMS_FA)"
                            else -> "Whisper Turbo Transcript"
                        }
                        activeChapter = EbookChapterContent(
                            index = -1,
                            title = title,
                            sentences = items,
                        )
                        textLoading = false
                        return@LaunchedEffect
                    }
                    if (ebookUri == null) {
                        textError = "Invalid eBook URI."
                        textLoading = false
                        return@LaunchedEffect
                    }
                    when (book.ebookFormat) {
                        EbookFormat.EPUB -> {
                            val meta = epubMeta ?: EbookReaderEngine.loadEpubMetadata(context, ebookUri).getOrElse { err ->
                                textError = err.message ?: "Failed to parse EPUB."
                                textLoading = false
                                return@LaunchedEffect
                            }.also { epubMeta = it }
                            val safeIdx = book.ebookChapterIndex.coerceIn(0, meta.spine.lastIndex)
                            val chapterRes = EbookReaderEngine.loadEpubChapter(context, ebookUri, meta.spine[safeIdx])
                            activeChapter = chapterRes.getOrNull()
                            lastLoadedEbookSentenceCount = activeChapter?.sentences?.size ?: 0
                            textError = chapterRes.exceptionOrNull()?.message
                        }
                        EbookFormat.TXT -> {
                            val res = EbookReaderEngine.loadTxtChapter(context, ebookUri, book.ebookDisplayName)
                            activeChapter = res.getOrNull()
                            lastLoadedEbookSentenceCount = activeChapter?.sentences?.size ?: 0
                            textError = res.exceptionOrNull()?.message
                        }
                        else -> {
                            textError = "Unsupported format."
                        }
                    }
                    textLoading = false
                }

                // Auto-switch EPUB chapter when active linked cue moves to another chapter.
                LaunchedEffect(activeSyncEntry?.chapterIndex, followLive, isShowingSyncedText, isTranscriptOnlyMap, epubMeta) {
                    if (!followLive || isShowingSyncedText || isTranscriptOnlyMap) return@LaunchedEffect
                    val spineSize = epubMeta?.spine?.size ?: return@LaunchedEffect
                    val targetChapter = EbookSyncHelpers.shouldAutoSwitchChapter(
                        currentChapterIndex = book.ebookChapterIndex,
                        activeEntry = activeSyncEntry,
                        isTranscriptOnly = isTranscriptOnlyMap,
                    ) ?: return@LaunchedEffect
                    if (targetChapter in 0 until spineSize) {
                        onUpdateBook { it.copy(ebookChapterIndex = targetChapter, ebookScrollOffsetPx = 0) }
                        liveSnapNonce++
                    }
                }

                if (textLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accentColor, modifier = Modifier.size(28.dp))
                    }
                } else if (textError != null || activeChapter == null) {
                    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(textError ?: "No text available.", color = SubcolabColors.DangerRed, fontSize = 13.sp)
                    }
                } else {
                    val chapter = activeChapter!!
                    val listStateKey = if (isShowingSyncedText) "synced_${book.syncMapPath}" else "ch_${chapter.index}_${book.ebookUriString}"
                    key(listStateKey) {
                        val listState = rememberLazyListState(
                            initialFirstVisibleItemIndex = 0,
                            initialFirstVisibleItemScrollOffset = if (isShowingSyncedText) 0 else book.ebookScrollOffsetPx.coerceAtLeast(0),
                        )
                        val activeSentenceListIndex = remember(chapter, activeSyncEntry, isShowingSyncedText, isTranscriptOnlyMap) {
                            EbookSyncHelpers.resolveRenderedListIndex(
                                sentences = chapter.sentences,
                                activeEntry = activeSyncEntry,
                                isTranscriptOnly = isShowingSyncedText || isTranscriptOnlyMap,
                                headerCount = 1,
                            )
                        }
                        val latestSpeed by rememberUpdatedState(book.ebookAutoScrollSpeedPxPerSec)
                        LaunchedEffect(autoScrollActive, isPlaying) {
                            if (!autoScrollActive || !isPlaying) return@LaunchedEffect
                            var lastNanos = 0L
                            while (isActive && autoScrollActive && isPlaying) {
                                val frameNanos = withFrameNanos { it }
                                if (lastNanos > 0L) {
                                    val dtSec = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                                    val consumed = listState.scrollBy(latestSpeed * dtSec)
                                    if (consumed == 0f && !listState.canScrollForward) {
                                        autoScrollActive = false
                                    }
                                }
                                lastNanos = frameNanos
                            }
                        }
                        LaunchedEffect(activeSentenceListIndex, followLive, liveSnapNonce, chapter.index) {
                            val target = activeSentenceListIndex ?: return@LaunchedEffect
                            if (followLive && !autoScrollActive) {
                                val safeMax = chapter.sentences.size // 1 header + sentences (0..sentences.size)
                                listState.animateScrollToItem(target.coerceIn(0, safeMax))
                            }
                        }
                        LaunchedEffect(
                            listState.firstVisibleItemIndex,
                            listState.layoutInfo.visibleItemsInfo.size,
                            activeSentenceListIndex,
                            hasSyncMapEntries,
                        ) {
                            val firstVis = listState.firstVisibleItemIndex
                            val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: firstVis
                            isLiveOffscreen = EbookSyncHelpers.shouldShowLivePill(
                                hasSyncEntries = hasSyncMapEntries,
                                activeItemIndex = activeSentenceListIndex,
                                firstVisibleIndex = firstVis,
                                lastVisibleIndex = lastVis,
                            )
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(touchGuardConnection)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    controlsVisible = !controlsVisible
                                },
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "chapter_header") {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = chapter.title,
                                        color = accentColor,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    val spineSize = if (isShowingSyncedText) 0 else epubMeta?.spine?.size ?: 0
                                    if (spineSize > 1) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = {
                                                    val prev = (book.ebookChapterIndex - 1).coerceAtLeast(0)
                                                    onUpdateBook { it.copy(ebookChapterIndex = prev, ebookScrollOffsetPx = 0) }
                                                },
                                                enabled = book.ebookChapterIndex > 0,
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous eBook chapter", tint = textColor)
                                            }
                                            Text(
                                                text = "${book.ebookChapterIndex + 1}/$spineSize",
                                                color = secondaryColor,
                                                fontSize = 11.sp,
                                            )
                                            IconButton(
                                                onClick = {
                                                    val next = (book.ebookChapterIndex + 1).coerceAtMost(spineSize - 1)
                                                    onUpdateBook { it.copy(ebookChapterIndex = next, ebookScrollOffsetPx = 0) }
                                                },
                                                enabled = book.ebookChapterIndex < spineSize - 1,
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Next eBook chapter", tint = textColor)
                                            }
                                        }
                                    }
                                }
                            }

                            itemsIndexed(chapter.sentences, key = { idx, _ -> "${chapter.index}_$idx" }) { idx, sentence ->
                                val matchingSync = remember(idx, sentence, syncMap, isShowingSyncedText, isTranscriptOnlyMap, syncByChapterAndSentence, syncBySentenceIndex) {
                                    if (isShowingSyncedText) {
                                        syncMap?.entries?.getOrNull(idx)
                                    } else if (isTranscriptOnlyMap) {
                                        syncBySentenceIndex[sentence.sentenceIndex]
                                    } else {
                                        syncByChapterAndSentence[sentence.chapterIndex to sentence.sentenceIndex]
                                    }
                                }
                                val isHighlighted = activeSyncEntry != null && (
                                    matchingSync?.id == activeSyncEntry.id ||
                                        (isShowingSyncedText && matchingSync?.sentenceIndex == activeSyncEntry.sentenceIndex && matchingSync.startMs == activeSyncEntry.startMs)
                                    )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isHighlighted) highlightColor else Color.Transparent)
                                        .drawBehind {
                                            if (isHighlighted) {
                                                drawRect(
                                                    color = accentColor,
                                                    topLeft = Offset.Zero,
                                                    size = Size(3.dp.toPx(), size.height),
                                                )
                                            }
                                        }
                                        .combinedClickable(
                                            onClick = {
                                                if (matchingSync != null) {
                                                    followLive = true
                                                    onSeekTo((matchingSync.startMs - book.syncOffsetMs).coerceAtLeast(0L))
                                                } else {
                                                    controlsVisible = !controlsVisible
                                                }
                                            },
                                            onLongClick = {
                                                if (matchingSync != null) {
                                                    val nextOffset = EbookSyncHelpers.computeReanchorOffsetMs(matchingSync.startMs, livePosMs)
                                                    onUpdateBook { it.copy(syncOffsetMs = nextOffset) }
                                                    followLive = true
                                                    Toast.makeText(
                                                        context,
                                                        "Re-anchored sync (${EbookSyncHelpers.formatSyncOffsetBadge(nextOffset)})",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            },
                                        )
                                        .padding(start = if (isHighlighted) 11.dp else 6.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (isShowingSyncedText && matchingSync != null) {
                                            Text(
                                                text = EbookSyncHelpers.formatTimestampCompact(matchingSync.startMs),
                                                color = if (isHighlighted) accentColor else secondaryColor.copy(alpha = 0.72f),
                                                fontSize = 10.sp,
                                                fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
                                            )
                                        }
                                        Text(
                                            text = sentence.text,
                                            color = if (isHighlighted) textColor else textColor.copy(alpha = 0.90f),
                                            fontFamily = fontFamily,
                                            fontStyle = FontStyle.Normal,
                                            fontSize = (if (sentence.isHeading) book.ebookFontSizeSp + 2 else book.ebookFontSizeSp).sp,
                                            fontWeight = if (sentence.isHeading || isHighlighted) FontWeight.SemiBold else FontWeight.Normal,
                                            lineHeight = ((book.ebookFontSizeSp * 1.52f).roundToInt()).sp,
                                        )
                                    }
                                }
                            }

                            item(key = "eof_spacer") {
                                Spacer(modifier = Modifier.height(64.dp))
                            }
                        }
                    }
                }
            }

            // Clean "Live" snap-back pill — switches to Synced Text or target chapter when needed.
            val showLiveForTranscriptSwitch = hasSyncMapEntries && isTranscriptOnlyMap && !isShowingSyncedText
            if (hasSyncMapEntries && (!followLive || isLiveOffscreen || showLiveForTranscriptSwitch) && (book.hasAttachedEbook || hasSyncMapEntries)) {
                Surface(
                    onClick = {
                        followLive = true
                        if (isTranscriptOnlyMap && !isShowingSyncedText) {
                            readerMode = SyncReaderMode.SYNCED_TEXT
                        } else if (!isShowingSyncedText && book.ebookFormat == EbookFormat.EPUB) {
                            val targetCh = EbookSyncHelpers.shouldAutoSwitchChapter(
                                currentChapterIndex = book.ebookChapterIndex,
                                activeEntry = activeSyncEntry,
                                isTranscriptOnly = isTranscriptOnlyMap,
                            )
                            if (targetCh != null) {
                                onUpdateBook { it.copy(ebookChapterIndex = targetCh, ebookScrollOffsetPx = 0) }
                            }
                        }
                        liveSnapNonce++
                    },
                    shape = RoundedCornerShape(99.dp),
                    color = accentColor,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "Live",
                        color = SubcolabColors.Obsidian,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }

        // Solid Opaque Bottom Dock with 3 clean sub-tabs (Read / Style / Sync) — NO 2s auto-hide!
        AnimatedVisibility(
            visible = controlsVisible && (book.hasAttachedEbook || hasSyncMapEntries),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val isPdfPageFlip = book.ebookFormat == EbookFormat.PDF && book.ebookPdfViewMode == EbookPdfViewMode.PAGE_FLIP
            Surface(
                color = dockSurfaceColor,
                border = BorderStroke(1.dp, secondaryColor.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Compact Sub-Tab Selector: Read | Style | Sync
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EbookDockTab.entries.forEach { tab ->
                            val selected = activeDockTab == tab
                            Surface(
                                onClick = { activeDockTab = tab },
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) accentColor.copy(alpha = 0.2f) else Color.Transparent,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) accentColor else secondaryColor.copy(alpha = 0.28f),
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                ) {
                                    Text(
                                        text = tab.label,
                                        color = if (selected) accentColor else textColor,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    when (activeDockTab) {
                        EbookDockTab.READ -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val running = if (isPdfPageFlip) autoFlipActive else autoScrollActive
                                Surface(
                                    onClick = {
                                        if (isPdfPageFlip) {
                                            autoFlipActive = !autoFlipActive
                                            if (autoFlipActive && !isPlaying) onTogglePlayPause()
                                        } else {
                                            autoScrollActive = !autoScrollActive
                                            if (autoScrollActive && !isPlaying) onTogglePlayPause()
                                        }
                                    },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (running) accentColor else accentColor.copy(alpha = 0.16f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPdfPageFlip) "Toggle auto flip" else "Toggle auto scroll",
                                            tint = if (running) SubcolabColors.Obsidian else accentColor,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = if (isPdfPageFlip) "Auto-Flip" else "Auto-Scroll",
                                            color = if (running) SubcolabColors.Obsidian else accentColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                                Slider(
                                    value = if (isPdfPageFlip) book.ebookAutoFlipSeconds.toFloat() else book.ebookAutoScrollSpeedPxPerSec,
                                    onValueChange = { v ->
                                        if (isPdfPageFlip) {
                                            onUpdateBook { it.copy(ebookAutoFlipSeconds = v.roundToInt().coerceIn(EbookSyncHelpers.MIN_AUTO_FLIP_SECONDS, EbookSyncHelpers.MAX_AUTO_FLIP_SECONDS)) }
                                        } else {
                                            onUpdateBook { it.copy(ebookAutoScrollSpeedPxPerSec = v.coerceIn(EbookSyncHelpers.MIN_AUTO_SCROLL_PX_PER_SEC, EbookSyncHelpers.MAX_AUTO_SCROLL_PX_PER_SEC)) }
                                        }
                                    },
                                    valueRange = if (isPdfPageFlip) {
                                        EbookSyncHelpers.MIN_AUTO_FLIP_SECONDS.toFloat()..EbookSyncHelpers.MAX_AUTO_FLIP_SECONDS.toFloat()
                                    } else {
                                        EbookSyncHelpers.MIN_AUTO_SCROLL_PX_PER_SEC..EbookSyncHelpers.MAX_AUTO_SCROLL_PX_PER_SEC
                                    },
                                    colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor),
                                    modifier = Modifier.weight(1f).height(24.dp),
                                )
                                Text(
                                    text = if (isPdfPageFlip) {
                                        EbookSyncHelpers.formatAutoFlipSeconds(book.ebookAutoFlipSeconds)
                                    } else {
                                        "${book.ebookAutoScrollSpeedPxPerSec.roundToInt()} px/s"
                                    },
                                    color = secondaryColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        followLive = true
                                        liveSnapNonce++
                                        onSeekBy(-10_000L)
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Rounded.Replay10, contentDescription = "Back 10 seconds", tint = textColor, modifier = Modifier.size(22.dp))
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Surface(
                                    onClick = onTogglePlayPause,
                                    shape = CircleShape,
                                    color = accentColor,
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Pause" else "Play",
                                            tint = SubcolabColors.Obsidian,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                IconButton(
                                    onClick = {
                                        followLive = true
                                        liveSnapNonce++
                                        onSeekBy(10_000L)
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10 seconds", tint = textColor, modifier = Modifier.size(22.dp))
                                }
                            }
                        }

                        EbookDockTab.STYLE -> {
                            // 6 Theme Swatches (includes Night Cream, brighter Soft Dark, warmer OLED Black)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                EbookTheme.entries.forEach { t ->
                                    val selected = book.ebookTheme == t
                                    Surface(
                                        onClick = { onUpdateBook { it.copy(ebookTheme = t) } },
                                        shape = RoundedCornerShape(99.dp),
                                        color = Color(t.backgroundArgb),
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) accentColor else secondaryColor.copy(alpha = 0.45f),
                                        ),
                                    ) {
                                        Text(
                                            text = t.label,
                                            color = Color(t.textArgb),
                                            fontSize = 10.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }

                            if (book.ebookFormat == EbookFormat.PDF) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("PDF Mode:", color = secondaryColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    EbookPdfViewMode.entries.forEach { mode ->
                                        val selected = book.ebookPdfViewMode == mode
                                        DockChip(
                                            label = mode.label,
                                            textColor = if (selected) accentColor else textColor,
                                            accentColor = if (selected) accentColor else secondaryColor.copy(alpha = 0.5f),
                                            onClick = { onUpdateBook { it.copy(ebookPdfViewMode = mode) } },
                                        )
                                    }
                                }
                            } else {
                                // Font family + comfortable text size stepper (14sp..28sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TranscriptFontFamily.entries.forEach { fam ->
                                            val selected = book.ebookFontFamily == fam
                                            DockChip(
                                                label = fam.label,
                                                textColor = if (selected) accentColor else textColor,
                                                accentColor = if (selected) accentColor else secondaryColor.copy(alpha = 0.45f),
                                                onClick = { onUpdateBook { it.copy(ebookFontFamily = fam) } },
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        DockChip(
                                            label = "A-",
                                            textColor = textColor,
                                            accentColor = accentColor,
                                            onClick = {
                                                onUpdateBook {
                                                    it.copy(
                                                        ebookFontSizeSp = (it.ebookFontSizeSp - 2).coerceIn(
                                                            EbookSyncHelpers.MIN_READER_FONT_SIZE_SP,
                                                            EbookSyncHelpers.MAX_READER_FONT_SIZE_SP,
                                                        ),
                                                    )
                                                }
                                            },
                                        )
                                        Text(
                                            text = "${book.ebookFontSizeSp}sp",
                                            color = textColor,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        DockChip(
                                            label = "A+",
                                            textColor = textColor,
                                            accentColor = accentColor,
                                            onClick = {
                                                onUpdateBook {
                                                    it.copy(
                                                        ebookFontSizeSp = (it.ebookFontSizeSp + 2).coerceIn(
                                                            EbookSyncHelpers.MIN_READER_FONT_SIZE_SP,
                                                            EbookSyncHelpers.MAX_READER_FONT_SIZE_SP,
                                                        ),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        EbookDockTab.SYNC -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                DockChip(
                                    label = if (isBookSyncing) "Cancel Sync" else "Sync Full Book",
                                    textColor = if (isBookSyncing) SubcolabColors.DangerRed else accentColor,
                                    accentColor = if (isBookSyncing) SubcolabColors.DangerRed else accentColor,
                                    onClick = {
                                        if (isBookSyncing) onCancelColabSync() else requestSyncWithResyncGuard(isQuick = false)
                                    },
                                )
                                if (!isBookSyncing) {
                                    DockChip(
                                        label = "Quick Sync (15m)",
                                        textColor = accentColor,
                                        accentColor = accentColor,
                                        onClick = { requestSyncWithResyncGuard(isQuick = true) },
                                    )
                                }
                                DockChip(
                                    label = "-1s",
                                    textColor = textColor,
                                    accentColor = accentColor,
                                    onClick = {
                                        onUpdateBook {
                                            it.copy(syncOffsetMs = EbookSyncHelpers.nudgeSyncOffsetMs(it.syncOffsetMs, -EbookSyncHelpers.SYNC_NUDGE_STEP_MS))
                                        }
                                    },
                                )
                                Text(
                                    text = EbookSyncHelpers.formatSyncOffsetBadge(book.syncOffsetMs),
                                    color = secondaryColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                DockChip(
                                    label = "+1s",
                                    textColor = textColor,
                                    accentColor = accentColor,
                                    onClick = {
                                        onUpdateBook {
                                            it.copy(syncOffsetMs = EbookSyncHelpers.nudgeSyncOffsetMs(it.syncOffsetMs, EbookSyncHelpers.SYNC_NUDGE_STEP_MS))
                                        }
                                    },
                                )
                                if (activeSyncEntry != null) {
                                    DockChip(
                                        label = "Re-anchor Here",
                                        textColor = textColor,
                                        accentColor = accentColor,
                                        onClick = {
                                            val nextOffset = EbookSyncHelpers.computeReanchorOffsetMs(activeSyncEntry.startMs, livePosMs)
                                            onUpdateBook { it.copy(syncOffsetMs = nextOffset) }
                                            followLive = true
                                            Toast.makeText(context, "Re-anchored sync (${EbookSyncHelpers.formatSyncOffsetBadge(nextOffset)})", Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                }
                            }
                            Text(
                                text = EbookSyncHelpers.formatSyncInfoSummary(syncMap, totalEbookSentences = lastLoadedEbookSentenceCount),
                                color = secondaryColor,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DockChip(
                                    label = "Replace eBook",
                                    textColor = textColor,
                                    accentColor = accentColor,
                                    onClick = {
                                        ebookPicker.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "application/octet-stream"))
                                    },
                                )
                                DockChip(
                                    label = "Remove eBook",
                                    textColor = SubcolabColors.DangerRed,
                                    accentColor = SubcolabColors.DangerRed,
                                    onClick = { showRemoveConfirm = true },
                                )
                                book.syncModeLabel?.takeIf { it.isNotBlank() }?.let { mode ->
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(
                                        text = mode,
                                        color = secondaryColor,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResyncConfirm) {
        AlertDialog(
            onDismissRequest = { showResyncConfirm = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = {
                Text(
                    if (pendingQuickResync) "Run Quick Sync (15m)?" else "Re-sync?",
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    if (pendingQuickResync) {
                        "This replaces the saved sync map with a fast 15-minute slice starting near ${EbookSyncHelpers.formatTimestampCompact(livePosMs)} (~1–2 min on Colab T4)."
                    } else {
                        "This audiobook already has a saved sync map. Re-running will re-encode audio chunks on your phone and rebuild the sync map on Colab T4."
                    },
                    color = SubcolabColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val runQuick = pendingQuickResync
                    showResyncConfirm = false
                    if (runQuick) launchQuickSyncNow() else onStartColabSync()
                }) {
                    Text(
                        if (pendingQuickResync) "Quick Sync (15m)" else "Re-sync",
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResyncConfirm = false }) {
                    Text("Cancel", color = SubcolabColors.TextSecondary)
                }
            },
        )
    }

    if (showRemoveConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Remove Attached eBook?", color = SubcolabColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This clears the attached eBook link and sync map for this audiobook. Your original file stays untouched on your device.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRemoveConfirm = false
                    onRemoveEbook()
                }) {
                    Text("Remove", color = SubcolabColors.DangerRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) {
                    Text("Cancel", color = SubcolabColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun DockChip(
    label: String,
    textColor: Color,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun PdfPageItem(
    session: BoundedPdfRendererSession,
    pageIndex: Int,
    targetWidthPx: Int,
    theme: EbookTheme,
    activeBox: PdfNormalizedBox?,
    highlightColor: Color,
    nativeColorFilter: android.graphics.ColorMatrixColorFilter?,
    onReanchorPage: () -> Unit,
) {
    var bitmap by remember(session, pageIndex, targetWidthPx) { mutableStateOf<Bitmap?>(session.getCachedPage(pageIndex)) }
    LaunchedEffect(session, pageIndex, targetWidthPx) {
        if (bitmap == null || bitmap?.isRecycled == true) {
            bitmap = session.renderPage(pageIndex, targetWidthPx)
        }
    }
    val bmp = bitmap
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(theme.backgroundArgb))
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null && !bmp.isRecycled) {
            val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(ratio),
            ) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.widget.ImageView(ctx).apply {
                            scaleType = android.widget.ImageView.ScaleType.FIT_XY
                        }
                    },
                    update = { iv ->
                        iv.setImageBitmap(bmp)
                        iv.colorFilter = nativeColorFilter
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (activeBox != null && activeBox.isValid) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = highlightColor,
                            topLeft = Offset(activeBox.x0 * size.width, activeBox.y0 * size.height),
                            size = Size(
                                (activeBox.x1 - activeBox.x0) * size.width,
                                (activeBox.y1 - activeBox.y0) * size.height,
                            ),
                        )
                    }
                }
                Surface(
                    onClick = onReanchorPage,
                    shape = RoundedCornerShape(6.dp),
                    color = Color(theme.surfaceArgb).copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                ) {
                    Text(
                        text = "p.${pageIndex + 1}",
                        color = Color(theme.secondaryTextArgb),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
        }
    }
}
