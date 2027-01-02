package com.subcolab.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.subcolab.android.model.AudiobookAutoRewindOption
import com.subcolab.android.model.AudiobookEngineHelpers
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookFilterMode
import com.subcolab.android.model.AudiobookSettingsState
import com.subcolab.android.model.AudiobookSortMode
import com.subcolab.android.model.AudiobookStatsState
import com.subcolab.android.model.AudiobookStatus
import com.subcolab.android.model.AudiobookViewMode
import com.subcolab.android.model.ListeningHistoryEntry
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.MoveItemKind
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.SleepTimerPreset
import com.subcolab.android.ui.components.DirectSpeedPickerPill
import com.subcolab.android.ui.components.LongFormSkipRow
import com.subcolab.android.ui.components.MoveToDialog
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.util.CoverTintCache
import com.subcolab.android.util.rememberCachedImageBitmap
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

@Composable
fun AudiobooksTabContent(
    audiobooks: List<AudiobookEntry>,
    settings: AudiobookSettingsState,
    stats: AudiobookStatsState,
    musicState: MusicPlaybackState,
    livePositionMsFlow: StateFlow<Long>?,
    videoFolders: List<PodcastFolder>,
    podcastFolders: List<PodcastFolder>,
    onImportAudiobooks: (uris: List<Uri>, asSingleMultiFileBook: Boolean, onDone: (added: Int, dups: Int, fails: Int) -> Unit) -> Unit,
    onPlayAudiobook: (book: AudiobookEntry, chapterIndex: Int, seekPositionMs: Long?) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSetBookSpeed: (bookId: String, speed: Float) -> Unit,
    onSetSleepTimer: (SleepTimerPreset) -> Unit,
    onSetVolumeBoostEnabled: (Boolean) -> Unit,
    onUndoJump: (bookId: String) -> Boolean,
    onUpdateSettings: ((AudiobookSettingsState) -> AudiobookSettingsState) -> Unit,
    onReorderChapters: (bookId: String, fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveChapter: (bookId: String, chapterIndex: Int) -> Unit,
    onMarkCompleted: (bookId: String) -> Unit,
    onResetProgress: (bookId: String) -> Unit,
    onMoveAudiobookToDestination: (book: AudiobookEntry, targetTab: MoveDestinationTab, targetFolderId: String?) -> Unit,
    onCreatePodcastFolder: (name: String, initialKeys: List<String>, parentFolderId: String?) -> PodcastFolder?,
    onDeleteAudiobook: (bookId: String) -> Unit,
    onBackfillAudiobookMetadata: (bookId: String) -> Unit = {},
    audiobookSyncJobState: com.subcolab.android.model.AudiobookSyncJobState = com.subcolab.android.model.AudiobookSyncJobState(),
    onAttachAudiobookEbook: (bookId: String, uriString: String, format: com.subcolab.android.model.EbookFormat, displayName: String) -> Unit = { _, _, _, _ -> },
    onRemoveAudiobookEbook: (bookId: String) -> Unit = {},
    onUpdateAudiobookEntry: (bookId: String, (AudiobookEntry) -> AudiobookEntry) -> Unit = { _, _ -> },
    onStartAudiobookSync: (bookId: String, rangeStartMs: Long, rangeDurationMs: Long) -> Unit = { _, _, _ -> },
    onCancelAudiobookSync: () -> Unit = {},
    globalKeepScreenAwake: Boolean = false,
) {
    val context = LocalContext.current
    val accent = SubcolabColors.AccentAudiobooks

    val bookIdsKey = remember(audiobooks) { audiobooks.map { it.id } }
    LaunchedEffect(bookIdsKey) {
        audiobooks.forEach { book ->
            val missingCover = book.coverArtPath.isNullOrBlank() || !java.io.File(book.coverArtPath).isFile
            val singleChapter = !book.isMultiFileBook && book.chapters.size <= 1
            if (missingCover || singleChapter) {
                onBackfillAudiobookMetadata(book.id)
            }
        }
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filterMode by rememberSaveable { mutableStateOf(AudiobookFilterMode.ALL) }
    var addMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var activePlayerBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTargetBook by remember { mutableStateOf<AudiobookEntry?>(null) }
    var moveTargetBook by remember { mutableStateOf<AudiobookEntry?>(null) }

    val singleImportLauncher = rememberLauncherForActivityResult(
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
            onImportAudiobooks(uris, false) { added, dups, fails ->
                val msg = buildString {
                    append(if (added == 1) "Added 1 audiobook" else "Added $added audiobooks")
                    if (dups > 0) append(" ($dups skipped)")
                    if (fails > 0) append(" ($fails failed)")
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val multiFileImportLauncher = rememberLauncherForActivityResult(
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
            onImportAudiobooks(uris, true) { added, dups, fails ->
                val msg = when {
                    added > 0 -> "Added multi-file audiobook (${uris.size} files)"
                    dups > 0 -> "Book already in library"
                    fails > 0 -> "Could not import selected files"
                    else -> "No files imported"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val continueListeningBook = remember(audiobooks) {
        AudiobookEngineHelpers.findContinueListeningBook(audiobooks)
    }
    val displayedBooks = remember(audiobooks, filterMode, searchQuery, settings.sortMode) {
        val filtered = AudiobookEngineHelpers.filterBooks(audiobooks, filterMode, searchQuery)
        AudiobookEngineHelpers.sortBooks(filtered, settings.sortMode)
    }
    val activePlayerBook = remember(audiobooks, activePlayerBookId) {
        activePlayerBookId?.let { id -> audiobooks.firstOrNull { it.id == id } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SubcolabColors.Obsidian)
            .padding(horizontal = 12.dp),
    ) {
        Spacer(modifier = Modifier.height(6.dp))

        // Search bar + compact "+" button on the same horizontal row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = "Search audiobooks or authors",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = SubcolabColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = SubcolabColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent.copy(alpha = 0.7f),
                    unfocusedBorderColor = SubcolabColors.BorderSubtle.copy(alpha = 0.65f),
                    focusedContainerColor = SubcolabColors.SurfaceDark,
                    unfocusedContainerColor = SubcolabColors.SurfaceDark,
                    cursorColor = accent,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            )

            Box {
                Surface(
                    onClick = { addMenuExpanded = true },
                    shape = RoundedCornerShape(12.dp),
                    color = accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add audiobook",
                            tint = accent,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = addMenuExpanded,
                    onDismissRequest = { addMenuExpanded = false },
                    containerColor = SubcolabColors.SurfaceDark,
                ) {
                    DropdownMenuItem(
                        text = { Text("Add Audiobook File", fontSize = 13.sp, color = SubcolabColors.TextPrimary) },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            addMenuExpanded = false
                            singleImportLauncher.launch(arrayOf("audio/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Add Multi-File Book", fontSize = 13.sp, color = SubcolabColors.TextPrimary) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            addMenuExpanded = false
                            multiFileImportLauncher.launch(arrayOf("audio/*"))
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Compact single-row filter chips + sort + grid/list toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AudiobookFilterMode.entries.forEach { mode ->
                    val selected = filterMode == mode
                    val chipLabel = when (mode) {
                        AudiobookFilterMode.ALL -> "All"
                        AudiobookFilterMode.IN_PROGRESS -> "In Progress"
                        AudiobookFilterMode.NOT_STARTED -> "Not Started"
                        AudiobookFilterMode.COMPLETED -> "Done"
                    }
                    Surface(
                        onClick = { filterMode = mode },
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) accent.copy(alpha = 0.2f) else SubcolabColors.SurfaceDark,
                        border = BorderStroke(
                            1.dp,
                            if (selected) accent.copy(alpha = 0.7f) else SubcolabColors.BorderSubtle.copy(alpha = 0.55f),
                        ),
                    ) {
                        Text(
                            text = chipLabel,
                            color = if (selected) accent else SubcolabColors.TextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            Box {
                Surface(
                    onClick = { sortMenuExpanded = true },
                    shape = RoundedCornerShape(9.dp),
                    color = SubcolabColors.SurfaceElevated,
                    border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.6f)),
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "Sort audiobooks",
                            tint = SubcolabColors.TextPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                    containerColor = SubcolabColors.SurfaceDark,
                ) {
                    AudiobookSortMode.entries.forEach { mode ->
                        val isSelected = settings.sortMode == mode
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = mode.label,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) accent else SubcolabColors.TextPrimary,
                                )
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onUpdateSettings { it.copy(sortMode = mode) }
                            },
                        )
                    }
                }
            }

            Surface(
                onClick = {
                    val next = if (settings.viewMode == AudiobookViewMode.GRID) AudiobookViewMode.LIST else AudiobookViewMode.GRID
                    onUpdateSettings { it.copy(viewMode = next) }
                },
                shape = RoundedCornerShape(9.dp),
                color = SubcolabColors.SurfaceElevated,
                border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.6f)),
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (settings.viewMode == AudiobookViewMode.GRID) {
                            Icons.AutoMirrored.Rounded.ViewList
                        } else {
                            Icons.Rounded.GridView
                        },
                        contentDescription = if (settings.viewMode == AudiobookViewMode.GRID) "Switch to list view" else "Switch to grid view",
                        tint = SubcolabColors.TextPrimary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (audiobooks.isEmpty()) {
            EmptyAudiobooksPlaceholder(
                accentColor = accent,
                onAddSingle = { singleImportLauncher.launch(arrayOf("audio/*")) },
                onAddMultiFile = { multiFileImportLauncher.launch(arrayOf("audio/*")) },
            )
        } else if (displayedBooks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No audiobooks match your current filter.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 13.sp,
                )
            }
        } else {
            val showHeaderCards = searchQuery.isBlank() && filterMode == AudiobookFilterMode.ALL
            val completedCount = remember(audiobooks) {
                AudiobookEngineHelpers.countCompletedBooks(audiobooks)
            }

            if (settings.viewMode == AudiobookViewMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    if (showHeaderCards && continueListeningBook != null) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "hero_continue") {
                            ContinueListeningHeroCard(
                                book = continueListeningBook,
                                isPlaying = musicState.activeAudiobookId == continueListeningBook.id && musicState.isPlaying,
                                isActiveBook = musicState.activeAudiobookId == continueListeningBook.id,
                                livePositionMsFlow = livePositionMsFlow,
                                accentColor = accent,
                                onPlayOrResume = {
                                    if (musicState.activeAudiobookId == continueListeningBook.id && musicState.isPrepared) {
                                        onTogglePlayPause()
                                    } else {
                                        onPlayAudiobook(continueListeningBook, continueListeningBook.resolvedChapterIndex, null)
                                    }
                                    activePlayerBookId = continueListeningBook.id
                                },
                                onOpenPlayer = { activePlayerBookId = continueListeningBook.id },
                                onSetSpeed = { spd -> onSetBookSpeed(continueListeningBook.id, spd) },
                            )
                        }
                    }
                    if (showHeaderCards) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "stats_mini") {
                            ListeningStatsMiniCard(
                                totalListenedMs = stats.totalListenedMs,
                                completedCount = completedCount,
                                accentColor = accent,
                            )
                        }
                    }
                    items(displayedBooks, key = { it.id }) { book ->
                        val isActive = musicState.activeAudiobookId == book.id
                        AudiobookGridCard(
                            book = book,
                            isActive = isActive,
                            isPlaying = isActive && musicState.isPlaying,
                            accentColor = accent,
                            onClick = { activePlayerBookId = book.id },
                            onPlay = {
                                if (isActive && musicState.isPrepared) onTogglePlayPause()
                                else onPlayAudiobook(book, book.resolvedChapterIndex, null)
                                activePlayerBookId = book.id
                            },
                            onSetSpeed = { spd -> onSetBookSpeed(book.id, spd) },
                            onMoveTo = { moveTargetBook = book },
                            onMarkCompleted = { onMarkCompleted(book.id) },
                            onResetProgress = { onResetProgress(book.id) },
                            onDelete = { deleteTargetBook = book },
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    if (showHeaderCards && continueListeningBook != null) {
                        item(key = "hero_continue") {
                            ContinueListeningHeroCard(
                                book = continueListeningBook,
                                isPlaying = musicState.activeAudiobookId == continueListeningBook.id && musicState.isPlaying,
                                isActiveBook = musicState.activeAudiobookId == continueListeningBook.id,
                                livePositionMsFlow = livePositionMsFlow,
                                accentColor = accent,
                                onPlayOrResume = {
                                    if (musicState.activeAudiobookId == continueListeningBook.id && musicState.isPrepared) {
                                        onTogglePlayPause()
                                    } else {
                                        onPlayAudiobook(continueListeningBook, continueListeningBook.resolvedChapterIndex, null)
                                    }
                                    activePlayerBookId = continueListeningBook.id
                                },
                                onOpenPlayer = { activePlayerBookId = continueListeningBook.id },
                                onSetSpeed = { spd -> onSetBookSpeed(continueListeningBook.id, spd) },
                            )
                        }
                    }
                    if (showHeaderCards) {
                        item(key = "stats_mini") {
                            ListeningStatsMiniCard(
                                totalListenedMs = stats.totalListenedMs,
                                completedCount = completedCount,
                                accentColor = accent,
                            )
                        }
                    }
                    items(displayedBooks, key = { it.id }) { book ->
                        val isActive = musicState.activeAudiobookId == book.id
                        AudiobookListRow(
                            book = book,
                            isActive = isActive,
                            isPlaying = isActive && musicState.isPlaying,
                            accentColor = accent,
                            onClick = { activePlayerBookId = book.id },
                            onPlay = {
                                if (isActive && musicState.isPrepared) onTogglePlayPause()
                                else onPlayAudiobook(book, book.resolvedChapterIndex, null)
                                activePlayerBookId = book.id
                            },
                            onSetSpeed = { spd -> onSetBookSpeed(book.id, spd) },
                            onMoveTo = { moveTargetBook = book },
                            onMarkCompleted = { onMarkCompleted(book.id) },
                            onResetProgress = { onResetProgress(book.id) },
                            onDelete = { deleteTargetBook = book },
                        )
                    }
                }
            }
        }
    }

    // Active Audiobook Player Sheet / Dialog
    if (activePlayerBook != null) {
        AudiobookPlayerDialog(
            book = activePlayerBook,
            settings = settings,
            musicState = musicState,
            livePositionMsFlow = livePositionMsFlow,
            accentColor = accent,
            onDismiss = { activePlayerBookId = null },
            onPlayChapter = { chapterIdx, seekPos ->
                onPlayAudiobook(activePlayerBook, chapterIdx, seekPos)
            },
            onTogglePlayPause = {
                if (musicState.activeAudiobookId == activePlayerBook.id && musicState.isPrepared) {
                    onTogglePlayPause()
                } else {
                    onPlayAudiobook(activePlayerBook, activePlayerBook.resolvedChapterIndex, null)
                }
            },
            onSeekTo = onSeekTo,
            onSeekBy = onSeekBy,
            onSetSpeed = { spd -> onSetBookSpeed(activePlayerBook.id, spd) },
            onSetSleepTimer = onSetSleepTimer,
            onSetVolumeBoost = onSetVolumeBoostEnabled,
            onUndoJump = {
                val restored = onUndoJump(activePlayerBook.id)
                Toast.makeText(
                    context,
                    if (restored) "Restored previous spot" else "No jump history yet",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onUpdateSettings = onUpdateSettings,
            onReorderChapter = { fromIdx, toIdx ->
                onReorderChapters(activePlayerBook.id, fromIdx, toIdx)
            },
            onRemoveChapter = { chapterIdx ->
                onRemoveChapter(activePlayerBook.id, chapterIdx)
            },
            onMarkCompleted = { onMarkCompleted(activePlayerBook.id) },
            onResetProgress = { onResetProgress(activePlayerBook.id) },
            onMoveTo = { moveTargetBook = activePlayerBook },
            globalKeepScreenAwake = globalKeepScreenAwake,
            syncJobState = audiobookSyncJobState,
            onAttachEbook = { uri, fmt, name -> onAttachAudiobookEbook(activePlayerBook.id, uri, fmt, name) },
            onRemoveEbook = { onRemoveAudiobookEbook(activePlayerBook.id) },
            onUpdateBook = { transform -> onUpdateAudiobookEntry(activePlayerBook.id, transform) },
            onStartColabSync = { onStartAudiobookSync(activePlayerBook.id, 0L, 0L) },
            onStartQuickColabSync = { startMs, durMs -> onStartAudiobookSync(activePlayerBook.id, startMs, durMs) },
            onCancelColabSync = onCancelAudiobookSync,
        )
    }

    moveTargetBook?.let { book ->
        MoveToDialog(
            title = "Move to…",
            subtitle = book.title,
            itemKind = MoveItemKind.AUDIOBOOK,
            initialTab = MoveDestinationTab.AUDIOBOOKS,
            initialFolderId = null,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            accentColor = accent,
            onDismiss = { moveTargetBook = null },
            onCreateFolder = { tab, folderName, parentId ->
                if (tab == MoveDestinationTab.PODCASTS) {
                    onCreatePodcastFolder(folderName, emptyList(), parentId)
                } else {
                    null
                }
            },
            onConfirm = { targetTab, targetFolderId ->
                onMoveAudiobookToDestination(book, targetTab, targetFolderId)
                moveTargetBook = null
                if (targetTab != MoveDestinationTab.AUDIOBOOKS && activePlayerBookId == book.id) {
                    activePlayerBookId = null
                }
                Toast.makeText(context, "Moved to ${targetTab.label}", Toast.LENGTH_SHORT).show()
            },
        )
    }

    deleteTargetBook?.let { book ->
        AlertDialog(
            onDismissRequest = { deleteTargetBook = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Remove Audiobook?", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Text(
                    text = "\"${book.title}\" will be removed from your library along with its progress, speed, and jump history. The original audio file on your device is not deleted.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetBook = null }) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = book.id
                        deleteTargetBook = null
                        if (activePlayerBookId == id) activePlayerBookId = null
                        onDeleteAudiobook(id)
                        Toast.makeText(context, "Removed from Audiobooks", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.DangerRed,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Remove", fontWeight = FontWeight.Bold)
                }
            },
        )
    }
}

@Composable
private fun EmptyAudiobooksPlaceholder(
    accentColor: Color,
    onAddSingle: () -> Unit,
    onAddMultiFile: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = accentColor.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Your Audiobooks shelf is empty",
            color = SubcolabColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Import single `.m4b` / `.mp3` files with embedded chapters or bundle multiple audio files into one book.",
            color = SubcolabColors.TextSecondary,
            fontSize = 12.5.sp,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onAddSingle,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = SubcolabColors.Obsidian),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Add File", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
            OutlinedButton(
                onClick = onAddMultiFile,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Multi-File Book", color = accentColor, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun ListeningStatsMiniCard(
    totalListenedMs: Long,
    completedCount: Int,
    accentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SubcolabColors.SurfaceDark,
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "LISTENING STATS",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${AudiobookEngineHelpers.formatHoursStat(totalListenedMs)} listened",
                    color = accentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "COMPLETED",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (completedCount == 1) "1 book" else "$completedCount books",
                    color = SubcolabColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun ContinueListeningHeroCard(
    book: AudiobookEntry,
    isPlaying: Boolean,
    isActiveBook: Boolean,
    livePositionMsFlow: StateFlow<Long>?,
    accentColor: Color,
    onPlayOrResume: () -> Unit,
    onOpenPlayer: () -> Unit,
    onSetSpeed: (Float) -> Unit,
) {
    val coverBitmap = rememberCachedImageBitmap(book.coverArtPath, maxSizePx = 220)
    Surface(
        onClick = onOpenPlayer,
        shape = RoundedCornerShape(14.dp),
        color = SubcolabColors.SurfaceDark,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.48f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CONTINUE LISTENING",
                    color = accentColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp,
                )
                DirectSpeedPickerPill(
                    playbackSpeed = book.playbackSpeed,
                    accentColor = accentColor,
                    onSelectSpeed = onSetSpeed,
                    horizontalPadding = 8.dp,
                    verticalPadding = 3.dp,
                    fontSize = 11.sp,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        color = SubcolabColors.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 18.sp,
                    )
                    if (!book.author.isNullOrBlank()) {
                        Text(
                            text = book.author,
                            color = SubcolabColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    HeroProgressLeaf(
                        book = book,
                        isActiveBook = isActiveBook,
                        livePositionMsFlow = livePositionMsFlow,
                        accentColor = accentColor,
                    )
                }
                Surface(
                    onClick = onPlayOrResume,
                    shape = CircleShape,
                    color = accentColor,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Resume",
                            tint = SubcolabColors.Obsidian,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroProgressLeaf(
    book: AudiobookEntry,
    isActiveBook: Boolean,
    livePositionMsFlow: StateFlow<Long>?,
    accentColor: Color,
) {
    val livePos = if (isActiveBook && livePositionMsFlow != null) {
        livePositionMsFlow.collectAsState().value
    } else {
        book.currentPositionMs
    }
    val snap = AudiobookEngineHelpers.computeDualProgress(book, book.resolvedChapterIndex, livePos)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        LinearProgressIndicator(
            progress = { snap.bookProgressFraction },
            color = accentColor,
            trackColor = SubcolabColors.SurfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
        )
        Text(
            text = "${(snap.bookProgressFraction * 100).toInt()}% • ${AudiobookEngineHelpers.formatRemainingLabel(snap.remainingBookMs)}",
            color = SubcolabColors.TextSecondary,
            fontSize = 10.5.sp,
        )
    }
}

@Composable
private fun AudiobookGridCard(
    book: AudiobookEntry,
    isActive: Boolean,
    isPlaying: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onMoveTo: () -> Unit,
    onMarkCompleted: () -> Unit,
    onResetProgress: () -> Unit,
    onDelete: () -> Unit,
) {
    val coverBitmap = rememberCachedImageBitmap(book.coverArtPath, maxSizePx = 220)
    val snap = remember(book) { AudiobookEngineHelpers.computeDualProgress(book) }
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = SubcolabColors.SurfaceDark,
        border = BorderStroke(
            1.dp,
            if (isActive) accentColor.copy(alpha = 0.7f) else SubcolabColors.BorderSubtle.copy(alpha = 0.55f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(accentColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(34.dp),
                    )
                }

                // Status label overlay at top-start
                val statusColor = when (book.status) {
                    AudiobookStatus.COMPLETED -> SubcolabColors.SagePrimary
                    AudiobookStatus.IN_PROGRESS -> accentColor
                    AudiobookStatus.NOT_STARTED -> SubcolabColors.TextSecondary
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = SubcolabColors.Obsidian.copy(alpha = 0.84f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = book.status.label,
                        color = statusColor,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                Surface(
                    onClick = onPlay,
                    shape = CircleShape,
                    color = accentColor.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = SubcolabColors.Obsidian,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(7.dp))
            LinearProgressIndicator(
                progress = { snap.bookProgressFraction },
                color = if (book.completed) SubcolabColors.SagePrimary else accentColor,
                trackColor = SubcolabColors.SurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp)),
            )
            Spacer(modifier = Modifier.height(6.dp))

            // Full wrapped title (no truncation!)
            Text(
                text = book.title,
                color = SubcolabColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 16.sp,
            )
            if (!book.author.isNullOrBlank()) {
                Text(
                    text = book.author,
                    color = SubcolabColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (book.completed) {
                        "Completed"
                    } else if (snap.totalBookMs > 0L) {
                        AudiobookEngineHelpers.formatRemainingLabel(snap.remainingBookMs)
                    } else {
                        "${book.chapters.size} ch."
                    },
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.sp,
                )
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(26.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Book options",
                            tint = SubcolabColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    AudiobookOverflowMenu(
                        expanded = menuExpanded,
                        book = book,
                        accentColor = accentColor,
                        onDismiss = { menuExpanded = false },
                        onPlay = onPlay,
                        onSetSpeed = onSetSpeed,
                        onMoveTo = onMoveTo,
                        onMarkCompleted = onMarkCompleted,
                        onResetProgress = onResetProgress,
                        onDelete = onDelete,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudiobookListRow(
    book: AudiobookEntry,
    isActive: Boolean,
    isPlaying: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onMoveTo: () -> Unit,
    onMarkCompleted: () -> Unit,
    onResetProgress: () -> Unit,
    onDelete: () -> Unit,
) {
    val coverBitmap = rememberCachedImageBitmap(book.coverArtPath, maxSizePx = 160)
    val snap = remember(book) { AudiobookEngineHelpers.computeDualProgress(book) }
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = SubcolabColors.SurfaceDark,
        border = BorderStroke(
            1.dp,
            if (isActive) accentColor.copy(alpha = 0.7f) else SubcolabColors.BorderSubtle.copy(alpha = 0.55f),
        ),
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
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = book.title,
                    color = SubcolabColors.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 17.sp,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!book.author.isNullOrBlank()) {
                        Text(
                            text = book.author,
                            color = SubcolabColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Text(
                        text = "• ${book.status.label}",
                        color = if (book.completed) SubcolabColors.SagePrimary else accentColor,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                LinearProgressIndicator(
                    progress = { snap.bookProgressFraction },
                    color = if (book.completed) SubcolabColors.SagePrimary else accentColor,
                    trackColor = SubcolabColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
                Text(
                    text = if (snap.totalBookMs > 0L) {
                        "${(snap.bookProgressFraction * 100).toInt()}% • ${AudiobookEngineHelpers.formatRemainingLabel(snap.remainingBookMs)}"
                    } else {
                        "${book.chapters.size} chapter(s)"
                    },
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.sp,
                )
            }
            IconButton(onClick = onPlay, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = accentColor,
                    modifier = Modifier.size(24.dp),
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Book options",
                        tint = SubcolabColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                AudiobookOverflowMenu(
                    expanded = menuExpanded,
                    book = book,
                    accentColor = accentColor,
                    onDismiss = { menuExpanded = false },
                    onPlay = onPlay,
                    onSetSpeed = onSetSpeed,
                    onMoveTo = onMoveTo,
                    onMarkCompleted = onMarkCompleted,
                    onResetProgress = onResetProgress,
                    onDelete = onDelete,
                )
            }
        }
    }
}

@Composable
private fun AudiobookOverflowMenu(
    expanded: Boolean,
    book: AudiobookEntry,
    accentColor: Color,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onMoveTo: () -> Unit,
    onMarkCompleted: () -> Unit,
    onResetProgress: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
    ) {
        DropdownMenuItem(
            text = { Text("Play / Resume", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp)) },
            onClick = { onDismiss(); onPlay() },
        )
        DropdownMenuItem(
            text = { Text("Move to…", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Rounded.DriveFileMove, contentDescription = null, tint = SubcolabColors.TextPrimary, modifier = Modifier.size(18.dp)) },
            onClick = { onDismiss(); onMoveTo() },
        )
        if (!book.completed) {
            DropdownMenuItem(
                text = { Text("Mark Completed", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SubcolabColors.SagePrimary, modifier = Modifier.size(18.dp)) },
                onClick = { onDismiss(); onMarkCompleted() },
            )
        }
        DropdownMenuItem(
            text = { Text("Reset Progress", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Rounded.Replay, contentDescription = null, tint = SubcolabColors.TextPrimary, modifier = Modifier.size(18.dp)) },
            onClick = { onDismiss(); onResetProgress() },
        )
        HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.4f))
        DropdownMenuItem(
            text = { Text("Remove from Library", fontSize = 13.sp, color = SubcolabColors.DangerRed) },
            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = SubcolabColors.DangerRed, modifier = Modifier.size(18.dp)) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

@Composable
private fun AudiobookPlayerDialog(
    book: AudiobookEntry,
    settings: AudiobookSettingsState,
    musicState: MusicPlaybackState,
    livePositionMsFlow: StateFlow<Long>?,
    accentColor: Color,
    onDismiss: () -> Unit,
    onPlayChapter: (chapterIndex: Int, seekPositionMs: Long?) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (SleepTimerPreset) -> Unit,
    onSetVolumeBoost: (Boolean) -> Unit,
    onUndoJump: () -> Unit,
    onUpdateSettings: ((AudiobookSettingsState) -> AudiobookSettingsState) -> Unit,
    onReorderChapter: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveChapter: (chapterIndex: Int) -> Unit,
    onMarkCompleted: () -> Unit,
    onResetProgress: () -> Unit,
    onMoveTo: () -> Unit,
    syncJobState: com.subcolab.android.model.AudiobookSyncJobState = com.subcolab.android.model.AudiobookSyncJobState(),
    onAttachEbook: (uriString: String, format: com.subcolab.android.model.EbookFormat, displayName: String) -> Unit = { _, _, _ -> },
    onRemoveEbook: () -> Unit = {},
    onUpdateBook: ((AudiobookEntry) -> AudiobookEntry) -> Unit = {},
    onStartColabSync: () -> Unit = {},
    onStartQuickColabSync: (startMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    onCancelColabSync: () -> Unit = {},
    globalKeepScreenAwake: Boolean = false,
) {
    val isActiveBook = musicState.activeAudiobookId == book.id
    val isPlaying = isActiveBook && musicState.isPlaying
    val currentChapterIdx = if (isActiveBook) musicState.activeAudiobookChapterIndex else book.resolvedChapterIndex
    val currentChapter = book.chapters.getOrNull(currentChapterIdx)

    val coverBitmap = rememberCachedImageBitmap(book.coverArtPath, maxSizePx = 360)
    var sampledTintArgb by remember(book.coverArtPath) { mutableStateOf(CoverTintCache.get(book.coverArtPath)) }
    LaunchedEffect(book.coverArtPath, settings.oledPlayerEnabled) {
        if (!settings.oledPlayerEnabled && !book.coverArtPath.isNullOrBlank()) {
            sampledTintArgb = CoverTintCache.getOrSample(book.coverArtPath)
        }
    }

    val backgroundBrush = if (settings.oledPlayerEnabled) {
        Brush.verticalGradient(listOf(Color.Black, Color.Black))
    } else {
        val topTint = sampledTintArgb?.let { Color(it) } ?: SubcolabColors.SurfaceDark
        Brush.verticalGradient(listOf(topTint, SubcolabColors.Obsidian, SubcolabColors.Obsidian))
    }

    var sleepMenuExpanded by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var activeSection by rememberSaveable { mutableStateOf(0) } // 0 = Controls, 1 = Chapters, 2 = Options

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundBrush)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Close player",
                        tint = SubcolabColors.TextPrimary,
                    )
                }
                Text(
                    text = if (isActiveBook) "NOW LISTENING" else "AUDIOBOOK",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
                IconButton(onClick = onMoveTo) {
                    Icon(
                        imageVector = Icons.Rounded.DriveFileMove,
                        contentDescription = "Move audiobook",
                        tint = SubcolabColors.TextPrimary,
                    )
                }
            }

            // Cover + metadata
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(196.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = book.title,
                    color = SubcolabColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 23.sp,
                )
                if (!book.author.isNullOrBlank()) {
                    Text(
                        text = book.author,
                        color = SubcolabColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
                if (currentChapter != null && book.chapters.size > 1) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Ch. ${currentChapterIdx + 1}/${book.chapters.size}: ${currentChapter.title}",
                        color = accentColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Dual progress bars (leaf composable observes livePositionMsFlow cleanly)
                AudiobookDualProgressLeaf(
                    book = book,
                    isActiveBook = isActiveBook,
                    activeChapterIdx = currentChapterIdx,
                    livePositionMsFlow = livePositionMsFlow,
                    accentColor = accentColor,
                    onSeekChapterPosition = { targetMs ->
                        if (isActiveBook) {
                            onSeekTo(targetMs)
                        } else {
                            onPlayChapter(currentChapterIdx, targetMs)
                        }
                    },
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Primary transport row: [ |◄ ]   ( ► / ❚❚ )   [ ►| ]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            if (currentChapterIdx > 0) onPlayChapter(currentChapterIdx - 1, 0L)
                        },
                        enabled = currentChapterIdx > 0,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous chapter",
                            tint = if (currentChapterIdx > 0) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.4f),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = accentColor,
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = SubcolabColors.Obsidian,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (currentChapterIdx < book.chapters.lastIndex) onPlayChapter(currentChapterIdx + 1, 0L)
                        },
                        enabled = currentChapterIdx < book.chapters.lastIndex,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next chapter",
                            tint = if (currentChapterIdx < book.chapters.lastIndex) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.4f),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Dedicated long-form skip row: [ -5m ] [ -1m ] [ -10s ] [ +10s ] [ +1m ] [ +5m ]
                LongFormSkipRow(
                    accentColor = accentColor,
                    onSeekBy = onSeekBy,
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Compact action bar: Speed | Sleep Timer | Undo Jump | History
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DirectSpeedPickerPill(
                        playbackSpeed = if (isActiveBook) musicState.playbackSpeed else book.playbackSpeed,
                        accentColor = accentColor,
                        onSelectSpeed = onSetSpeed,
                        contentDescription = "Audiobook speed",
                    )

                    Box {
                        val sleepActive = musicState.sleepTimerPreset != SleepTimerPreset.OFF
                        val sleepLabel = when (musicState.sleepTimerPreset) {
                            SleepTimerPreset.OFF -> "Sleep"
                            SleepTimerPreset.END_OF_CHAPTER -> "End Ch."
                            else -> {
                                val mins = ((musicState.sleepTimerRemainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                                "${mins}m"
                            }
                        }
                        Surface(
                            onClick = { sleepMenuExpanded = true },
                            shape = RoundedCornerShape(10.dp),
                            color = if (sleepActive) accentColor.copy(alpha = 0.18f) else SubcolabColors.SurfaceElevated,
                            border = BorderStroke(1.dp, if (sleepActive) accentColor.copy(alpha = 0.65f) else SubcolabColors.BorderSubtle),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = "Sleep timer",
                                    tint = if (sleepActive) accentColor else SubcolabColors.TextPrimary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = sleepLabel,
                                    color = if (sleepActive) accentColor else SubcolabColors.TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = sleepMenuExpanded,
                            onDismissRequest = { sleepMenuExpanded = false },
                            containerColor = SubcolabColors.SurfaceDark,
                        ) {
                            SleepTimerPreset.entries.forEach { preset ->
                                val selected = musicState.sleepTimerPreset == preset
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = preset.label,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) accentColor else SubcolabColors.TextPrimary,
                                            fontSize = 13.sp,
                                        )
                                    },
                                    onClick = {
                                        sleepMenuExpanded = false
                                        onSetSleepTimer(preset)
                                    },
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = onUndoJump,
                        enabled = book.listeningHistory.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        color = SubcolabColors.SurfaceElevated,
                        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo jump",
                                tint = if (book.listeningHistory.isNotEmpty()) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.4f),
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Undo",
                                color = if (book.listeningHistory.isNotEmpty()) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.4f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Surface(
                        onClick = { showHistorySheet = true },
                        shape = RoundedCornerShape(10.dp),
                        color = SubcolabColors.SurfaceElevated,
                        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = "Listening history",
                                tint = SubcolabColors.TextPrimary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "${book.listeningHistory.size}",
                                color = SubcolabColors.TextPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Section selector: Chapters | eBook | Options
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("Chapters (${book.chapters.size})", "eBook", "Options").forEachIndexed { idx, label ->
                        val selected = activeSection == idx
                        Surface(
                            onClick = { activeSection = idx },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) accentColor.copy(alpha = 0.18f) else SubcolabColors.SurfaceDark,
                            border = BorderStroke(1.dp, if (selected) accentColor else SubcolabColors.BorderSubtle.copy(alpha = 0.6f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 8.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) accentColor else SubcolabColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (activeSection == 0) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val canManageMulti = book.isMultiFileBook && book.chapters.size > 1
                        book.chapters.forEachIndexed { idx, ch ->
                            val selected = idx == currentChapterIdx
                            Surface(
                                onClick = {
                                    val seekPos = if (!book.isMultiFileBook && ch.startOffsetMs > 0L) ch.startOffsetMs else 0L
                                    onPlayChapter(idx, seekPos)
                                },
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) accentColor.copy(alpha = 0.16f) else SubcolabColors.SurfaceDark.copy(alpha = 0.7f),
                                border = BorderStroke(1.dp, if (selected) accentColor.copy(alpha = 0.5f) else Color.Transparent),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "${idx + 1}.",
                                        color = if (selected) accentColor else SubcolabColors.TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ch.title,
                                            color = if (selected) accentColor else SubcolabColors.TextPrimary,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (ch.durationMs > 0L) {
                                            Text(
                                                text = AudiobookEngineHelpers.formatDurationCompact(ch.durationMs),
                                                color = SubcolabColors.TextSecondary,
                                                fontSize = 10.5.sp,
                                            )
                                        }
                                    }
                                    if (canManageMulti) {
                                        IconButton(
                                            onClick = { if (idx > 0) onReorderChapter(idx, idx - 1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.size(26.dp),
                                        ) {
                                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(15.dp))
                                        }
                                        IconButton(
                                            onClick = { if (idx < book.chapters.lastIndex) onReorderChapter(idx, idx + 1) },
                                            enabled = idx < book.chapters.lastIndex,
                                            modifier = Modifier.size(26.dp),
                                        ) {
                                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(15.dp))
                                        }
                                        IconButton(
                                            onClick = { onRemoveChapter(idx) },
                                            modifier = Modifier.size(26.dp),
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Remove chapter", tint = SubcolabColors.DangerRed, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (activeSection == 1) {
                    AudiobookEbookView(
                        book = book,
                        isPlaying = isPlaying,
                        livePositionMsFlow = if (isActiveBook) livePositionMsFlow else null,
                        fallbackPositionMs = if (isActiveBook) musicState.positionMs else book.currentPositionMs,
                        accentColor = accentColor,
                        syncJobState = syncJobState,
                        onTogglePlayPause = onTogglePlayPause,
                        onSeekTo = { targetMs ->
                            if (isActiveBook) onSeekTo(targetMs) else onPlayChapter(currentChapterIdx, targetMs)
                        },
                        onSeekBy = onSeekBy,
                        onAttachEbook = onAttachEbook,
                        onRemoveEbook = onRemoveEbook,
                        onUpdateBook = onUpdateBook,
                        onStartColabSync = onStartColabSync,
                        onStartQuickColabSync = onStartQuickColabSync,
                        onCancelColabSync = onCancelColabSync,
                        globalKeepScreenAwake = globalKeepScreenAwake,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp),
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Auto-Rewind selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Auto-Rewind on Resume", color = SubcolabColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AudiobookAutoRewindOption.entries.forEach { opt ->
                                    val selected = settings.autoRewindSec == opt.seconds
                                    Surface(
                                        onClick = { onUpdateSettings { it.copy(autoRewindSec = opt.seconds) } },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) accentColor.copy(alpha = 0.2f) else SubcolabColors.SurfaceDark,
                                        border = BorderStroke(1.dp, if (selected) accentColor else SubcolabColors.BorderSubtle),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                                            Text(
                                                text = opt.label,
                                                color = if (selected) accentColor else SubcolabColors.TextPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Volume Boost toggle
                        PlayerOptionToggleRow(
                            title = "Volume Boost",
                            subtitle = "Uses built-in LoudnessEnhancer while active (released on pause/stop).",
                            checked = settings.volumeBoostEnabled,
                            accentColor = accentColor,
                            onCheckedChange = onSetVolumeBoost,
                        )

                        // Pure OLED Black toggle
                        PlayerOptionToggleRow(
                            title = "Pure OLED Black Player",
                            subtitle = "Disable cover-art background tint for true black display.",
                            checked = settings.oledPlayerEnabled,
                            accentColor = accentColor,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(oledPlayerEnabled = enabled) } },
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onMarkCompleted,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Mark Done", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onResetProgress,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Reset", fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }

    if (showHistorySheet) {
        AlertDialog(
            onDismissRequest = { showHistorySheet = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Listening History (Max 15)", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                if (book.listeningHistory.isEmpty()) {
                    Text("No jump history recorded yet.", color = SubcolabColors.TextSecondary, fontSize = 13.sp)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        book.listeningHistory.asReversed().forEach { entry: ListeningHistoryEntry ->
                            val chTitle = book.chapters.getOrNull(entry.chapterIndex)?.title ?: "Ch. ${entry.chapterIndex + 1}"
                            Surface(
                                onClick = {
                                    showHistorySheet = false
                                    onPlayChapter(entry.chapterIndex, entry.timestampMs)
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = SubcolabColors.SurfaceElevated,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(chTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${entry.reason.label} • ${AudiobookEngineHelpers.formatDurationCompact(entry.timestampMs)}",
                                            color = SubcolabColors.TextSecondary,
                                            fontSize = 11.sp,
                                        )
                                    }
                                    Text("Jump", color = accentColor, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistorySheet = false }) { Text("Close") }
            },
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AudiobookDualProgressLeaf(
    book: AudiobookEntry,
    isActiveBook: Boolean,
    activeChapterIdx: Int,
    livePositionMsFlow: StateFlow<Long>?,
    accentColor: Color,
    onSeekChapterPosition: (Long) -> Unit,
) {
    val livePos = if (isActiveBook && livePositionMsFlow != null) {
        livePositionMsFlow.collectAsState().value
    } else {
        book.currentPositionMs
    }
    val snap = AudiobookEngineHelpers.computeDualProgress(book, activeChapterIdx, livePos)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val sliderValue = if (isDragging) dragFraction else snap.chapterProgressFraction
    val isEmbedded = !book.isMultiFileBook && book.chapters.any { it.startOffsetMs > 0L }

    val showTotalBookBar = book.chapters.size > 1
    val clampedFrac = sliderValue.coerceIn(0f, 1f)

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Chapter / playback seekbar (circular thumb centered cleanly at 0%..100%)
        Slider(
            value = clampedFrac,
            onValueChange = {
                isDragging = true
                dragFraction = it
            },
            onValueChangeFinished = {
                val ch = book.chapters.getOrNull(activeChapterIdx)
                val baseOffset = if (isEmbedded) ch?.startOffsetMs ?: 0L else 0L
                val dur = snap.chapterDurationMs.takeIf { it > 0L } ?: snap.totalBookMs
                val targetMs = baseOffset + (dragFraction.coerceIn(0f, 1f) * dur).toLong()
                isDragging = false
                onSeekChapterPosition(targetMs)
            },
            thumb = {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                )
            },
            track = { _ ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(SubcolabColors.SurfaceElevated),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(clampedFrac)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accentColor),
                    )
                }
            },
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = SubcolabColors.SurfaceElevated,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (showTotalBookBar) {
                    "Ch: ${AudiobookEngineHelpers.formatDurationCompact(snap.chapterPositionMs)}"
                } else {
                    AudiobookEngineHelpers.formatDurationCompact(snap.chapterPositionMs)
                },
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            Text(
                text = AudiobookEngineHelpers.formatDurationCompact(
                    if (snap.chapterDurationMs > 0L) snap.chapterDurationMs else snap.totalBookMs,
                ),
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
        }

        if (showTotalBookBar) {
            Spacer(modifier = Modifier.height(6.dp))

            // Total Book progress bar (uses Audiobooks orange/amber accent)
            LinearProgressIndicator(
                progress = { snap.bookProgressFraction },
                color = accentColor,
                trackColor = SubcolabColors.SurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = String.format(Locale.US, "Book: %.0f%%", snap.bookProgressFraction * 100f),
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.5.sp,
                )
                Text(
                    text = AudiobookEngineHelpers.formatRemainingLabel(snap.remainingBookMs),
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.5.sp,
                )
            }
        }
    }
}

@Composable
private fun PlayerOptionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accentColor: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SubcolabColors.SurfaceDark,
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = SubcolabColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = SubcolabColors.TextSecondary, fontSize = 11.sp, lineHeight = 14.sp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(checkedThumbColor = SubcolabColors.Obsidian, checkedTrackColor = accentColor),
            )
        }
    }
}
