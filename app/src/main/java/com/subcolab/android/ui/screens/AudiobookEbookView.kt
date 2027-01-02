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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import com.subcolab.android.model.AudiobookSyncJobMode
import com.subcolab.android.model.AudiobookSyncJobState
import com.subcolab.android.model.AudiobookSyncMap
import com.subcolab.android.model.AudiobookSyncScope
import com.subcolab.android.model.EbookChapterContent
import com.subcolab.android.model.EbookDockTab
import com.subcolab.android.model.EbookFormat
import com.subcolab.android.model.EbookPdfViewMode
import com.subcolab.android.model.EbookSentenceItem
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.EbookTheme
import com.subcolab.android.model.FlattenedEbookDocument
import com.subcolab.android.model.FlattenedReaderItem
import com.subcolab.android.model.LiveTabBehavior
import com.subcolab.android.model.LocalTranscriptMatcher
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
            TranscriptFontFamily.SANS -> FontFamily(
                Font(R.font.transcript_sans, weight = FontWeight.Normal, style = FontStyle.Normal),
                Font(R.font.transcript_sans, weight = FontWeight.Medium, style = FontStyle.Normal),
                Font(R.font.transcript_sans, weight = FontWeight.SemiBold, style = FontStyle.Normal),
                Font(R.font.transcript_sans, weight = FontWeight.Bold, style = FontStyle.Normal),
            )
            TranscriptFontFamily.SERIF -> FontFamily(
                Font(R.font.transcript_serif, weight = FontWeight.Normal, style = FontStyle.Normal),
                Font(R.font.transcript_serif, weight = FontWeight.Medium, style = FontStyle.Normal),
                Font(R.font.transcript_serif, weight = FontWeight.SemiBold, style = FontStyle.Normal),
                Font(R.font.transcript_serif, weight = FontWeight.Bold, style = FontStyle.Normal),
            )
            TranscriptFontFamily.MONO -> FontFamily(
                Font(R.font.transcript_mono, weight = FontWeight.Normal, style = FontStyle.Normal),
                Font(R.font.transcript_mono, weight = FontWeight.Medium, style = FontStyle.Normal),
                Font(R.font.transcript_mono, weight = FontWeight.SemiBold, style = FontStyle.Normal),
                Font(R.font.transcript_mono, weight = FontWeight.Bold, style = FontStyle.Normal),
            )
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
    onStartColabSync: (mode: AudiobookSyncJobMode, rangeStartMs: Long, rangeDurationMs: Long) -> Unit,
    onCancelColabSync: () -> Unit,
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
    var pendingSyncMode by remember { mutableStateOf(AudiobookSyncJobMode.EBOOK_CTC) }
    var syncScope by remember { mutableStateOf(AudiobookSyncScope.FULL) }
    var isLocalMatching by remember { mutableStateOf(false) }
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

    // Separated storage files per audiobook:
    // - ebook_sync.json  -> strictly mapped to attached eBook
    // - transcript.json  -> standalone Whisper Turbo transcript
    // Losslessly migrates any legacy single sync_map.json (never overwrites existing separated files).
    var ebookSyncMap by remember(book.id) { mutableStateOf<AudiobookSyncMap?>(null) }
    var transcriptMap by remember(book.id) { mutableStateOf<AudiobookSyncMap?>(null) }
    var ebookSyncFilePath by remember(book.id) { mutableStateOf<String?>(book.ebookSyncPath) }
    var transcriptFilePath by remember(book.id) { mutableStateOf<String?>(book.transcriptPath) }

    LaunchedEffect(book.id, book.ebookSyncPath, book.transcriptPath, book.syncMapPath) {
        val syncDir = File(context.filesDir, EbookSyncHelpers.AUDIOBOOK_SYNC_DIR_NAME)
        val loaded = withContext(Dispatchers.IO) {
            val migration = EbookSyncHelpers.migrateLegacySyncMapFiles(
                syncDir = syncDir,
                bookId = book.id,
                legacySyncMapPath = book.syncMapPath,
            )
            val resolvedEbookFile = book.ebookSyncPath
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it) }
                ?.takeIf { it.isFile && it.length() > 0L }
                ?: migration.ebookSyncFile
            val resolvedTranscriptFile = book.transcriptPath
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it) }
                ?.takeIf { it.isFile && it.length() > 0L }
                ?: migration.transcriptFile

            val parsedEbook = resolvedEbookFile?.let { f ->
                EbookSyncHelpers.parseSyncMapJson(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault(""))
                    .getOrNull()
                    ?.takeIf { it.entries.isNotEmpty() && it.mode != AudiobookSyncMap.MODE_CTC_FAILED }
            }
            val parsedTranscript = resolvedTranscriptFile?.let { f ->
                EbookSyncHelpers.parseSyncMapJson(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault(""))
                    .getOrNull()
                    ?.takeIf { it.entries.isNotEmpty() }
            }
            Triple(migration, resolvedEbookFile?.absolutePath to parsedEbook, resolvedTranscriptFile?.absolutePath to parsedTranscript)
        }
        val (migration, ebookPair, transcriptPair) = loaded
        ebookSyncFilePath = ebookPair.first
        ebookSyncMap = ebookPair.second
        transcriptFilePath = transcriptPair.first
        transcriptMap = transcriptPair.second

        val needEbookPathUpdate = ebookPair.first != null && ebookPair.first != book.ebookSyncPath
        val needTranscriptPathUpdate = transcriptPair.first != null && transcriptPair.first != book.transcriptPath
        if (migration.migratedFromLegacy || needEbookPathUpdate || needTranscriptPathUpdate) {
            onUpdateBook { cur ->
                val nextEbookPath = if (ebookPair.first != null && cur.ebookSyncPath.isNullOrBlank()) ebookPair.first else cur.ebookSyncPath
                val nextEbookMode = if (nextEbookPath != null && cur.ebookSyncModeLabel.isNullOrBlank()) {
                    when (ebookPair.second?.mode) {
                        AudiobookSyncMap.MODE_LOCAL_MATCH -> "Local Match (0 GPU)"
                        AudiobookSyncMap.MODE_CTC_ALIGNMENT -> "CTC Aligned"
                        else -> cur.syncModeLabel ?: "Synced"
                    }
                } else {
                    cur.ebookSyncModeLabel
                }
                val nextTranscriptPath = if (transcriptPair.first != null && cur.transcriptPath.isNullOrBlank()) transcriptPair.first else cur.transcriptPath
                val nextTranscriptMode = if (nextTranscriptPath != null && cur.transcriptModeLabel.isNullOrBlank()) {
                    if (transcriptPair.second?.scannedPdfFallback == true) "Whisper Turbo (Scanned PDF)" else "Whisper Turbo"
                } else {
                    cur.transcriptModeLabel
                }
                cur.copy(
                    ebookSyncPath = nextEbookPath,
                    ebookSyncModeLabel = nextEbookMode,
                    transcriptPath = nextTranscriptPath,
                    transcriptModeLabel = nextTranscriptMode,
                )
            }
        }
    }

    val hasEbookSyncEntries = ebookSyncMap?.entries?.isNotEmpty() == true
    val hasTranscriptEntries = transcriptMap?.entries?.isNotEmpty() == true

    // Strictly separate tabs: NEVER auto-switch from eBook to Transcript!
    var readerMode by remember(book.id, book.hasAttachedEbook) {
        mutableStateOf(if (book.hasAttachedEbook) SyncReaderMode.EBOOK else SyncReaderMode.TRANSCRIPT)
    }
    val isShowingTranscript = !book.hasAttachedEbook || readerMode == SyncReaderMode.TRANSCRIPT
    val activeReaderMap = if (isShowingTranscript) transcriptMap else ebookSyncMap
    val activeReaderHasEntries = activeReaderMap?.entries?.isNotEmpty() == true

    val activeSyncResolution = remember(activeReaderMap, livePosMs, book.syncOffsetMs) {
        EbookSyncHelpers.resolveActiveSyncEntry(activeReaderMap, livePosMs, book.syncOffsetMs)
    }
    val activeSyncMatch = activeSyncResolution as? ActiveSyncResolution.Matched
    val activeSyncEntry: SyncMapEntry? = activeSyncMatch?.entry
    val activeSyncEntryIndex: Int? = activeSyncMatch?.entryIndex
    val outOfRangeLiveToast = remember(activeReaderMap, livePosMs, book.syncOffsetMs) {
        EbookSyncHelpers.outOfRangeLiveMessage(activeReaderMap, livePosMs, book.syncOffsetMs)
    }
    val (ebookByChapterAndSentence, _) = remember(ebookSyncMap) {
        EbookSyncHelpers.buildSyncMapLookupIndex(ebookSyncMap)
    }
    val liveTabBehavior = EbookSyncHelpers.resolveLiveActionForTab(
        activeTab = if (isShowingTranscript) SyncReaderMode.TRANSCRIPT else SyncReaderMode.EBOOK,
        hasEbookSyncEntries = hasEbookSyncEntries,
        hasTranscriptEntries = hasTranscriptEntries,
    )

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
        readerMode = SyncReaderMode.EBOOK
        controlsVisible = true
    }

    val isBookSyncing = syncJobState.isRunning && syncJobState.activeBookId == book.id
    var lastLoadedEbookSentenceCount by remember(book.id) { mutableIntStateOf(0) }

    fun launchColabSyncFor(mode: AudiobookSyncJobMode) {
        if (syncScope == AudiobookSyncScope.QUICK_15M) {
            val (winStart, winDur) = EbookSyncHelpers.computeQuickSyncRangeFromStart(
                totalDurationMs = book.resolvedTotalDurationMs,
            )
            onStartColabSync(mode, winStart, winDur)
        } else {
            onStartColabSync(mode, 0L, 0L)
        }
    }

    fun requestColabSync(mode: AudiobookSyncJobMode) {
        if (isBookSyncing || isLocalMatching) return
        val needsConfirm = when (mode) {
            AudiobookSyncJobMode.EBOOK_CTC -> hasEbookSyncEntries
            AudiobookSyncJobMode.TRANSCRIPT_WHISPER -> hasTranscriptEntries
        }
        if (needsConfirm) {
            pendingSyncMode = mode
            showResyncConfirm = true
        } else {
            launchColabSyncFor(mode)
        }
    }

    fun runLocalMatchNow() {
        val loadedTranscript = transcriptMap
        val uriStr = book.ebookUriString
        val fmt = book.ebookFormat
        if (loadedTranscript == null || loadedTranscript.entries.isEmpty() || uriStr.isNullOrBlank() || fmt == null) {
            return
        }
        if (fmt == EbookFormat.PDF) {
            Toast.makeText(context, "PDF text match needs Sync eBook (Colab)", Toast.LENGTH_SHORT).show()
            return
        }
        if (isLocalMatching || isBookSyncing) return
        isLocalMatching = true
        scope.launch {
            try {
                val uri = Uri.parse(uriStr)
                val allSentences = withContext(Dispatchers.IO) {
                    when (fmt) {
                        EbookFormat.EPUB -> {
                            val meta = EbookReaderEngine.loadEpubMetadata(context, uri).getOrThrow()
                            buildList {
                                meta.spine.forEach { spineEntry ->
                                    val ch = EbookReaderEngine.loadEpubChapter(context, uri, spineEntry).getOrNull()
                                    if (ch != null) addAll(ch.sentences)
                                }
                            }
                        }
                        EbookFormat.TXT -> {
                            val ch = EbookReaderEngine.loadTxtChapter(context, uri, book.ebookDisplayName).getOrThrow()
                            ch.sentences
                        }
                        EbookFormat.PDF -> emptyList()
                    }
                }
                if (allSentences.isEmpty()) {
                    Toast.makeText(context, "No readable text found in attached eBook.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val matchResult = withContext(Dispatchers.Default) {
                    LocalTranscriptMatcher.matchTranscriptToEbook(
                        ebookSentences = allSentences,
                        transcriptMap = loadedTranscript,
                    )
                }
                if (matchResult.stats.matchedSentences == 0) {
                    Toast.makeText(
                        context,
                        "No matching sentences found between Transcript and eBook.",
                        Toast.LENGTH_LONG,
                    ).show()
                    return@launch
                }
                val destFile = withContext(Dispatchers.IO) {
                    val syncDir = File(context.filesDir, EbookSyncHelpers.AUDIOBOOK_SYNC_DIR_NAME).apply { mkdirs() }
                    val file = File(syncDir, EbookSyncHelpers.ebookSyncFileNameForBook(book.id))
                    EbookSyncHelpers.writeSyncMapAtomically(file, matchResult.syncMap)
                    file
                }
                ebookSyncFilePath = destFile.absolutePath
                ebookSyncMap = matchResult.syncMap
                lastLoadedEbookSentenceCount = matchResult.stats.totalEbookSentences
                onUpdateBook { cur ->
                    cur.copy(
                        ebookSyncPath = destFile.absolutePath,
                        ebookSyncModeLabel = "Local Match (0 GPU)",
                    )
                }
                readerMode = SyncReaderMode.EBOOK
                followLive = true
                liveSnapNonce++
                Toast.makeText(
                    context,
                    "Matched ${matchResult.stats.matchedSentences}/${matchResult.stats.totalEbookSentences} sentences (${matchResult.stats.matchPercent}%) locally",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (t: Throwable) {
                Toast.makeText(context, "Local match failed: ${t.message ?: "Unknown error"}", Toast.LENGTH_LONG).show()
            } finally {
                isLocalMatching = false
            }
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

        // Compact [ eBook ] | [ Transcript ] pill bar (strictly separate views, never auto-switches!).
        if ((book.hasAttachedEbook || hasTranscriptEntries) && !isBookSyncing) {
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
                    if (book.hasAttachedEbook) {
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
                                    fontFamily = fontFamily,
                                    fontStyle = FontStyle.Normal,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = accentColor.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, accentColor),
                        ) {
                            Text(
                                text = SyncReaderMode.TRANSCRIPT.label,
                                color = accentColor,
                                fontFamily = fontFamily,
                                fontStyle = FontStyle.Normal,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    val rightLabel = if (isShowingTranscript) {
                        EbookSyncHelpers.formatTranscriptBadge(transcriptMap)
                    } else {
                        when {
                            !hasEbookSyncEntries -> "Not synced"
                            ebookSyncMap?.mode == AudiobookSyncMap.MODE_LOCAL_MATCH -> "Local Match"
                            else -> "CTC Aligned"
                        }
                    }
                    Text(
                        text = rightLabel,
                        color = secondaryColor,
                        fontFamily = fontFamily,
                        fontStyle = FontStyle.Normal,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Main reading viewport
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (!book.hasAttachedEbook && !hasTranscriptEntries) {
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
                        onClick = { requestColabSync(AudiobookSyncJobMode.TRANSCRIPT_WHISPER) },
                        enabled = !isBookSyncing,
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = accentColor, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Get Transcript (Whisper)", color = accentColor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (book.ebookFormat == EbookFormat.PDF && book.hasAttachedEbook && !isShowingTranscript) {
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
                                hasSyncEntries = hasEbookSyncEntries,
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
                                hasSyncEntries = hasEbookSyncEntries,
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
                                    val firstOnPage = ebookSyncMap?.entries?.firstOrNull { it.pageIndex == pageIdx }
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
                                hasSyncEntries = hasEbookSyncEntries,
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
                                hasSyncEntries = hasEbookSyncEntries,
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
                                        val firstOnPage = ebookSyncMap?.entries?.firstOrNull { it.pageIndex == pageIdx }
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
                // One continuous LazyColumn across the entire EPUB / TXT / Transcript (virtualized -> tiny RAM).
                val ebookUri = remember(book.ebookUriString) { book.ebookUriString?.let { runCatching { Uri.parse(it) }.getOrNull() } }
                var flattenedDoc by remember(ebookUri, book.ebookFormat, transcriptMap, isShowingTranscript) {
                    mutableStateOf<FlattenedEbookDocument?>(null)
                }
                var textError by remember(ebookUri, isShowingTranscript) { mutableStateOf<String?>(null) }
                var textLoading by remember(ebookUri, book.ebookFormat, isShowingTranscript) { mutableStateOf(true) }
                var chapterMenuOpen by remember { mutableStateOf(false) }

                LaunchedEffect(ebookUri, book.ebookFormat, transcriptMap, isShowingTranscript) {
                    textLoading = true
                    textError = null
                    if (isShowingTranscript) {
                        val loadedMap = transcriptMap
                        if (loadedMap == null || loadedMap.entries.isEmpty()) {
                            flattenedDoc = null
                            textLoading = false
                            return@LaunchedEffect
                        }
                        val items = loadedMap.entries.mapIndexed { idx, entry ->
                            EbookSentenceItem(
                                sentenceIndex = entry.sentenceIndex.takeIf { it >= 0 } ?: idx,
                                chapterIndex = entry.chapterIndex,
                                text = entry.text,
                            )
                        }
                        val title = if (loadedMap.scannedPdfFallback) {
                            "Whisper Transcript (Scanned PDF)"
                        } else {
                            "Whisper Turbo Transcript"
                        }
                        flattenedDoc = EbookSyncHelpers.flattenChaptersForContinuousReader(
                            chapters = listOf(EbookChapterContent(index = -1, title = title, sentences = items)),
                            isTranscriptOnly = true,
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
                            val meta = EbookReaderEngine.loadEpubMetadata(context, ebookUri).getOrElse { err ->
                                textError = err.message ?: "Failed to parse EPUB."
                                textLoading = false
                                return@LaunchedEffect
                            }
                            val allChaptersRes = EbookReaderEngine.loadAllEpubChapters(context, ebookUri, meta)
                            val allChapters = allChaptersRes.getOrNull()
                            if (allChapters != null) {
                                val doc = EbookSyncHelpers.flattenChaptersForContinuousReader(allChapters, isTranscriptOnly = false)
                                flattenedDoc = doc
                                lastLoadedEbookSentenceCount = doc.totalSentences
                            } else {
                                textError = allChaptersRes.exceptionOrNull()?.message ?: "Failed to load EPUB chapters."
                            }
                        }
                        EbookFormat.TXT -> {
                            val res = EbookReaderEngine.loadTxtChapter(context, ebookUri, book.ebookDisplayName)
                            val ch = res.getOrNull()
                            if (ch != null) {
                                val doc = EbookSyncHelpers.flattenChaptersForContinuousReader(listOf(ch), isTranscriptOnly = false)
                                flattenedDoc = doc
                                lastLoadedEbookSentenceCount = doc.totalSentences
                            } else {
                                textError = res.exceptionOrNull()?.message
                            }
                        }
                        else -> {
                            textError = "Unsupported format."
                        }
                    }
                    textLoading = false
                }

                if (textLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accentColor, modifier = Modifier.size(28.dp))
                    }
                } else if (isShowingTranscript && !hasTranscriptEntries) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "No Transcript Yet",
                            color = textColor,
                            fontFamily = fontFamily,
                            fontStyle = FontStyle.Normal,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Generate a standalone Whisper Turbo transcript on Colab T4. It will stay separate from your eBook sync.",
                            color = secondaryColor,
                            fontFamily = fontFamily,
                            fontStyle = FontStyle.Normal,
                            fontSize = 12.sp,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { requestColabSync(AudiobookSyncJobMode.TRANSCRIPT_WHISPER) },
                            enabled = !isBookSyncing,
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                text = "Get Transcript (Whisper)",
                                color = accentColor,
                                fontFamily = fontFamily,
                                fontStyle = FontStyle.Normal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else if (textError != null || flattenedDoc == null || flattenedDoc!!.isEmpty) {
                    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = textError ?: "No text available.",
                            color = SubcolabColors.DangerRed,
                            fontFamily = fontFamily,
                            fontStyle = FontStyle.Normal,
                            fontSize = 13.sp,
                        )
                    }
                } else {
                    val doc = flattenedDoc!!
                    val listStateKey = if (isShowingTranscript) "transcript_${transcriptFilePath ?: book.id}" else "book_${book.ebookUriString}"
                    key(listStateKey) {
                        val initialFlatIdx = remember(doc, book.ebookChapterIndex, isShowingTranscript) {
                            if (isShowingTranscript) 0 else (doc.chapterHeaderFlatIndex[book.ebookChapterIndex] ?: 0)
                        }
                        val listState = rememberLazyListState(
                            initialFirstVisibleItemIndex = initialFlatIdx.coerceIn(0, (doc.items.size - 1).coerceAtLeast(0)),
                            initialFirstVisibleItemScrollOffset = 0,
                        )
                        val activeFlatIndex = remember(doc, activeSyncEntry, activeSyncEntryIndex, isShowingTranscript) {
                            EbookSyncHelpers.resolveFlattenedItemIndex(
                                doc = doc,
                                activeEntry = activeSyncEntry,
                                activeEntryIndex = activeSyncEntryIndex,
                                isTranscriptOnly = isShowingTranscript,
                            )
                        }
                        val currentHeader = remember(doc, listState.firstVisibleItemIndex) {
                            EbookSyncHelpers.resolveCurrentChapterHeader(doc, listState.firstVisibleItemIndex)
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
                        LaunchedEffect(activeFlatIndex, followLive, liveSnapNonce) {
                            val target = activeFlatIndex ?: return@LaunchedEffect
                            if (followLive && !autoScrollActive) {
                                listState.animateScrollToItem(target.coerceIn(0, doc.items.lastIndex))
                            }
                        }
                        LaunchedEffect(
                            listState.firstVisibleItemIndex,
                            listState.layoutInfo.visibleItemsInfo.size,
                            activeFlatIndex,
                            activeReaderHasEntries,
                            currentHeader?.chapterIndex,
                        ) {
                            val firstVis = listState.firstVisibleItemIndex
                            val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: firstVis
                            isLiveOffscreen = EbookSyncHelpers.shouldShowLivePill(
                                hasSyncEntries = activeReaderHasEntries,
                                activeItemIndex = activeFlatIndex,
                                firstVisibleIndex = firstVis,
                                lastVisibleIndex = lastVis,
                            )
                            if (!isShowingTranscript && currentHeader != null && currentHeader.chapterIndex != book.ebookChapterIndex) {
                                onUpdateBook { it.copy(ebookChapterIndex = currentHeader.chapterIndex, ebookScrollOffsetPx = 0) }
                            }
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            // Compact tappable chapter indicator / jump dropdown (replaces manual < 1/30 > wall).
                            if (!isShowingTranscript && doc.chapters.size > 1 && currentHeader != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 4.dp),
                                ) {
                                    Surface(
                                        onClick = { chapterMenuOpen = true },
                                        shape = RoundedCornerShape(99.dp),
                                        color = surfaceColor.copy(alpha = 0.92f),
                                        border = BorderStroke(1.dp, secondaryColor.copy(alpha = 0.25f)),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            val chNum = String.format(java.util.Locale.US, "%02d", currentHeader.displayNumber)
                                            Text(
                                                text = "$chNum ${currentHeader.title} • ${currentHeader.displayNumber}/${currentHeader.totalChapters}",
                                                color = secondaryColor,
                                                fontFamily = fontFamily,
                                                fontStyle = FontStyle.Normal,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            Icon(
                                                Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = "Jump to chapter",
                                                tint = accentColor,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = chapterMenuOpen,
                                        onDismissRequest = { chapterMenuOpen = false },
                                        containerColor = dockSurfaceColor,
                                    ) {
                                        doc.chapters.forEach { ch ->
                                            val isCur = ch.chapterIndex == currentHeader.chapterIndex
                                            val chNum = String.format(java.util.Locale.US, "%02d", ch.displayNumber)
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "$chNum ${ch.title}",
                                                        color = if (isCur) accentColor else textColor,
                                                        fontFamily = fontFamily,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                                onClick = {
                                                    chapterMenuOpen = false
                                                    autoScrollActive = false
                                                    followLive = false
                                                    onUpdateBook { it.copy(ebookChapterIndex = ch.chapterIndex, ebookScrollOffsetPx = 0) }
                                                    scope.launch {
                                                        listState.animateScrollToItem(ch.flatIndex.coerceIn(0, doc.items.lastIndex))
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }

                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .nestedScroll(touchGuardConnection)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        controlsVisible = !controlsVisible
                                    },
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                itemsIndexed(
                                    items = doc.items,
                                    key = { _, item ->
                                        when (item) {
                                            is FlattenedReaderItem.ChapterHeader -> "hdr_${item.chapterIndex}_${item.flatIndex}"
                                            is FlattenedReaderItem.SentenceRow -> "row_${item.chapterIndex}_${item.sentenceIndex}_${item.flatIndex}"
                                        }
                                    },
                                ) { _, item ->
                                    when (item) {
                                        is FlattenedReaderItem.ChapterHeader -> {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = if (item.flatIndex == 0) 2.dp else 18.dp, bottom = 6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                if (item.flatIndex > 0) {
                                                    HorizontalDivider(color = secondaryColor.copy(alpha = 0.22f))
                                                }
                                                val prefix = if (!isShowingTranscript && item.totalChapters > 1) {
                                                    "${String.format(java.util.Locale.US, "%02d", item.displayNumber)} "
                                                } else {
                                                    ""
                                                }
                                                Text(
                                                    text = "$prefix${item.title}",
                                                    color = accentColor,
                                                    fontFamily = fontFamily,
                                                    fontStyle = FontStyle.Normal,
                                                    fontSize = 15.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        is FlattenedReaderItem.SentenceRow -> {
                                            val matchingSync = remember(item, transcriptMap, isShowingTranscript, ebookByChapterAndSentence) {
                                                if (isShowingTranscript) {
                                                    item.transcriptEntryIndex?.let { transcriptMap?.entries?.getOrNull(it) }
                                                } else {
                                                    ebookByChapterAndSentence[item.chapterIndex to item.sentenceIndex]
                                                }
                                            }
                                            val isHighlighted = activeSyncEntry != null && (
                                                matchingSync?.id == activeSyncEntry.id ||
                                                    (isShowingTranscript && matchingSync?.sentenceIndex == activeSyncEntry.sentenceIndex && matchingSync.startMs == activeSyncEntry.startMs)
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
                                                                autoScrollActive = false
                                                                followLive = true
                                                                onSeekTo((matchingSync.startMs - book.syncOffsetMs).coerceAtLeast(0L))
                                                            } else {
                                                                if (!isShowingTranscript) {
                                                                    Toast.makeText(
                                                                        context,
                                                                        EbookSyncHelpers.UNSYNCED_LINE_TAP_MESSAGE,
                                                                        Toast.LENGTH_SHORT,
                                                                    ).show()
                                                                }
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
                                                    if (isShowingTranscript && matchingSync != null) {
                                                        Text(
                                                            text = EbookSyncHelpers.formatTimestampCompact(matchingSync.startMs),
                                                            color = if (isHighlighted) accentColor else secondaryColor.copy(alpha = 0.72f),
                                                            fontFamily = fontFamily,
                                                            fontStyle = FontStyle.Normal,
                                                            fontSize = 10.sp,
                                                            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
                                                        )
                                                    }
                                                    Text(
                                                        text = item.text,
                                                        color = if (isHighlighted) textColor else textColor.copy(alpha = 0.90f),
                                                        fontFamily = fontFamily,
                                                        fontStyle = FontStyle.Normal,
                                                        fontSize = (if (item.isHeading) book.ebookFontSizeSp + 2 else book.ebookFontSizeSp).sp,
                                                        fontWeight = if (item.isHeading || isHighlighted) FontWeight.SemiBold else FontWeight.Normal,
                                                        lineHeight = ((book.ebookFontSizeSp * 1.52f).roundToInt()).sp,
                                                    )
                                                }
                                            }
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
            }

            // Strictly separated Live behavior per active tab:
            // - eBook tab NEVER jumps over to Transcript! Shows a 1-tap hint if ebook_sync.json is missing.
            // - Transcript tab scrolls strictly inside Transcript using transcript.json.
            if (liveTabBehavior == LiveTabBehavior.SHOW_EBOOK_NOT_SYNCED_HINT && !isBookSyncing) {
                Surface(
                    onClick = {
                        controlsVisible = true
                        activeDockTab = EbookDockTab.SYNC
                    },
                    shape = RoundedCornerShape(99.dp),
                    color = dockSurfaceColor,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "eBook not synced yet — open Sync",
                        color = accentColor,
                        fontFamily = fontFamily,
                        fontStyle = FontStyle.Normal,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            } else if (
                liveTabBehavior == LiveTabBehavior.SCROLL_ACTIVE &&
                (!followLive || isLiveOffscreen || outOfRangeLiveToast != null)
            ) {
                Surface(
                    onClick = {
                        val oorMsg = EbookSyncHelpers.outOfRangeLiveMessage(activeReaderMap, livePosMs, book.syncOffsetMs)
                        if (oorMsg != null) {
                            Toast.makeText(context, oorMsg, Toast.LENGTH_SHORT).show()
                        } else {
                            autoScrollActive = false
                            followLive = true
                            liveSnapNonce++
                        }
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
                        fontFamily = fontFamily,
                        fontStyle = FontStyle.Normal,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }

        // Solid Opaque Bottom Dock with 3 clean sub-tabs (Read / Style / Sync) — NO 2s auto-hide!
        AnimatedVisibility(
            visible = controlsVisible && (book.hasAttachedEbook || hasTranscriptEntries),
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
                            // Row 1: Two compact status badges + Full | 15m scope toggle for Colab runs.
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "eBook Sync: ${EbookSyncHelpers.formatEbookSyncBadge(ebookSyncMap, lastLoadedEbookSentenceCount)}",
                                        color = if (hasEbookSyncEntries) accentColor else secondaryColor,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Transcript: ${EbookSyncHelpers.formatTranscriptBadge(transcriptMap)}",
                                        color = if (hasTranscriptEntries) textColor else secondaryColor,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    AudiobookSyncScope.entries.forEach { scopeOption ->
                                        val selected = syncScope == scopeOption
                                        Surface(
                                            onClick = { syncScope = scopeOption },
                                            shape = RoundedCornerShape(7.dp),
                                            color = if (selected) accentColor.copy(alpha = 0.22f) else Color.Transparent,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) accentColor else secondaryColor.copy(alpha = 0.35f),
                                            ),
                                        ) {
                                            Text(
                                                text = scopeOption.label,
                                                color = if (selected) accentColor else textColor,
                                                fontSize = 10.5.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                                maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            // Row 2: 3 clear independent actions (never overwrite each other).
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (isBookSyncing) {
                                    DockChip(
                                        label = "Cancel Sync",
                                        textColor = SubcolabColors.DangerRed,
                                        accentColor = SubcolabColors.DangerRed,
                                        onClick = onCancelColabSync,
                                    )
                                } else {
                                    if (book.hasAttachedEbook) {
                                        DockChip(
                                            label = "Sync eBook (CTC)",
                                            textColor = accentColor,
                                            accentColor = accentColor,
                                            enabled = !isLocalMatching,
                                            onClick = { requestColabSync(AudiobookSyncJobMode.EBOOK_CTC) },
                                        )
                                    }
                                    DockChip(
                                        label = "Get Transcript (Whisper)",
                                        textColor = textColor,
                                        accentColor = accentColor,
                                        enabled = !isLocalMatching,
                                        onClick = { requestColabSync(AudiobookSyncJobMode.TRANSCRIPT_WHISPER) },
                                    )
                                    if (book.hasAttachedEbook && hasTranscriptEntries) {
                                        DockChip(
                                            label = if (isLocalMatching) "Matching…" else "Match Locally (0 GPU)",
                                            textColor = if (isLocalMatching) secondaryColor else accentColor,
                                            accentColor = accentColor,
                                            enabled = !isLocalMatching,
                                            onClick = { runLocalMatchNow() },
                                        )
                                    }
                                }
                            }

                            if (book.hasAttachedEbook && hasTranscriptEntries && book.ebookFormat == EbookFormat.PDF) {
                                Text(
                                    text = "PDF text match needs Sync eBook (Colab)",
                                    color = secondaryColor,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else if (!syncJobState.isRunning && !syncJobState.ctcReason.isNullOrBlank()) {
                                Text(
                                    text = "CTC_REASON=${syncJobState.ctcReason}",
                                    color = SubcolabColors.DangerRed,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Row 3: offset nudge + eBook management.
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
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
                                DockChip(
                                    label = if (book.hasAttachedEbook) "Replace eBook" else "Add eBook",
                                    textColor = textColor,
                                    accentColor = accentColor,
                                    onClick = {
                                        ebookPicker.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "application/octet-stream"))
                                    },
                                )
                                if (book.hasAttachedEbook) {
                                    DockChip(
                                        label = "Remove eBook",
                                        textColor = SubcolabColors.DangerRed,
                                        accentColor = SubcolabColors.DangerRed,
                                        onClick = { showRemoveConfirm = true },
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
        val isTranscriptJob = pendingSyncMode == AudiobookSyncJobMode.TRANSCRIPT_WHISPER
        val scopeLabel = if (syncScope == AudiobookSyncScope.QUICK_15M) "15m slice" else "full audiobook"
        AlertDialog(
            onDismissRequest = { showResyncConfirm = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = {
                Text(
                    if (isTranscriptJob) "Re-generate?" else "Re-sync eBook?",
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    if (isTranscriptJob) {
                        "A saved Whisper transcript already exists. Re-running will overwrite transcript.json ($scopeLabel) on Colab T4 and keep ebook_sync.json untouched."
                    } else {
                        "Saved eBook sync data already exists. Re-running CTC alignment ($scopeLabel) will overwrite ebook_sync.json only and keep transcript.json untouched."
                    },
                    color = SubcolabColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val mode = pendingSyncMode
                    showResyncConfirm = false
                    launchColabSyncFor(mode)
                }) {
                    Text(
                        if (isTranscriptJob) "Re-generate" else "Re-sync",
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
                    "This clears the attached eBook link and ebook_sync.json for this audiobook. Your original file and saved Whisper transcript stay untouched.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRemoveConfirm = false
                    ebookSyncMap = null
                    ebookSyncFilePath = null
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
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, accentColor.copy(alpha = if (enabled) 0.45f else 0.2f)),
    ) {
        Text(
            text = label,
            color = if (enabled) textColor else textColor.copy(alpha = 0.5f),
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
