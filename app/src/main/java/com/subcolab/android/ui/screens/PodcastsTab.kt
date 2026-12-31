package com.subcolab.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.media.ExtractedTrackQuery
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioScanStatus
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.CanonicalMediaIdentity
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.MediaFolderTree
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.MoveItemKind
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.PlaybackSpeedOptions
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.model.TranscriptFontFamily
import com.subcolab.android.model.TranscriptHelpers
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.ui.components.MoveToDialog
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.util.MediaDateFormatter
import com.subcolab.android.util.rememberCachedImageBitmap
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs

private val PODCAST_SPEED_OPTIONS = PlaybackSpeedOptions.ALL

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastsTabContent(
    audioTracks: List<AudioTrackItem>,
    videoPodcastTracks: List<AudioTrackItem> = emptyList(),
    podcastFolders: List<PodcastFolder> = emptyList(),
    podcastResumeStates: Map<String, PodcastResumeState>,
    podcastPositionsMs: Map<String, Long>,
    podcastPlaybackSpeed: Float,
    musicState: MusicPlaybackState,
    livePositionMsFlow: StateFlow<Long>? = null,
    trackLyricsStates: Map<String, TrackLyricsState>,
    audioScanStatus: AudioScanStatus = AudioScanStatus(),
    isDownloadJobRunning: Boolean,
    activeRunningPackId: String? = null,
    onPlayTrack: (AudioTrackItem, List<AudioTrackItem>) -> Unit,
    onPlayVideoPodcast: (String) -> Unit = {},
    onOpenInFfmpegEditor: (AudioTrackItem) -> Unit = {},
    onOpenMultipleInFfmpegEditor: (List<AudioTrackItem>) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onPlayNext: (AudioTrackItem) -> Unit,
    onAddToQueue: (AudioTrackItem) -> Unit,
    onDownloadVideoForPack: (String?) -> String?,
    onEditTrackMetadata: (track: AudioTrackItem, title: String, artist: String?, album: String?, year: String?, renameFile: Boolean) -> Boolean = { _, _, _, _, _, _ -> false },
    onDeleteTrack: (AudioTrackItem, Boolean) -> Unit,
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery,
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit,
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit,
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit,
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit,
    onStopWhisperLyrics: (String) -> Unit = {},
    onDeleteTrackLyrics: (AudioTrackItem) -> Unit = {},
    onAddTranslationAndTranslitToLyrics: (AudioTrackItem) -> Unit = {},
    onRemoveFromPodcasts: (AudioTrackItem) -> Unit,
    onHideTrack: (AudioTrackItem) -> Unit,
    onMarkAsPlayed: (AudioTrackItem) -> Unit,
    onResetProgress: (AudioTrackItem) -> Unit,
    onSetPodcastSpeed: (Float) -> Unit,
    transcriptFontFamily: TranscriptFontFamily = TranscriptFontFamily.SANS,
    transcriptTextSizeSp: Int = TranscriptHelpers.DEFAULT_TEXT_SIZE_SP,
    onSetTranscriptFontFamily: (TranscriptFontFamily) -> Unit = {},
    onSetTranscriptTextSizeSp: (Int) -> Unit = {},
    onExportTranscriptTxt: (fileName: String, content: String) -> Unit = { _, _ -> },
    onCreatePodcastFolder: (name: String, initialItemKeys: List<String>, parentFolderId: String?) -> PodcastFolder? = { _, _, _ -> null },
    onRenamePodcastFolder: (folderId: String, newName: String) -> Boolean = { _, _ -> false },
    onMovePodcastFolder: (folderId: String, targetParentId: String?) -> Boolean = { _, _ -> false },
    onDeletePodcastFolder: (folderId: String) -> Unit = {},
    onAddItemsToPodcastFolder: (folderId: String, itemKeys: List<String>) -> Unit = { _, _ -> },
    onRemoveItemFromPodcastFolder: (folderId: String, itemKey: String) -> Unit = { _, _ -> },
    onSetItemPodcastFolders: (itemKey: String, folderIds: Set<String>) -> Unit = { _, _ -> },
    onOpenNowPlayingSheet: (initialTab: Int) -> Unit,
    onBrowseAudioTab: () -> Unit,
    videoFolders: List<PodcastFolder> = emptyList(),
    initialActiveFolderId: String? = null,
    onActiveFolderChanged: (String?) -> Unit = {},
    onMoveTrackToDestination: (AudioTrackItem, MoveDestinationTab, String?) -> Unit = { _, _, _ -> },
    onCreateVideoFolder: (String, List<String>, String?) -> PodcastFolder? = { _, _, _ -> null },
    onImportPodcastUris: (List<Uri>, targetFolderId: String?) -> Unit = { _, _ -> },
    onRescanAudio: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var searchQuery by remember { mutableStateOf("") }
    var activeFolderId by remember(initialActiveFolderId) { mutableStateOf<String?>(initialActiveFolderId) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameFolderTarget by remember { mutableStateOf<PodcastFolder?>(null) }
    var moveFolderTarget by remember { mutableStateOf<PodcastFolder?>(null) }
    var deleteFolderTarget by remember { mutableStateOf<PodcastFolder?>(null) }
    var addToFolderTarget by remember { mutableStateOf<AudioTrackItem?>(null) }
    var addEpisodesFolderTarget by remember { mutableStateOf<PodcastFolder?>(null) }

    var isSelectMode by remember { mutableStateOf(false) }
    var selectedTrackIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var multiMoveTargets by remember { mutableStateOf<List<AudioTrackItem>>(emptyList()) }

    var lyricsDialogTrack by remember { mutableStateOf<AudioTrackItem?>(null) }
    var metadataDialogTrack by remember { mutableStateOf<AudioTrackItem?>(null) }
    var trackInfoDialogTarget by remember { mutableStateOf<AudioTrackItem?>(null) }
    var deleteTargetTrack by remember { mutableStateOf<AudioTrackItem?>(null) }

    val activeFolder = remember(podcastFolders, activeFolderId) {
        activeFolderId?.let { id -> podcastFolders.firstOrNull { it.id == id } }
    }
    LaunchedEffect(activeFolder?.id) {
        onActiveFolderChanged(activeFolder?.id)
    }
    val breadcrumbPath = remember(podcastFolders, activeFolderId) {
        MediaFolderTree.breadcrumbLabel(podcastFolders, activeFolderId)
    }
    BackHandler(enabled = isSelectMode || activeFolder != null) {
        if (isSelectMode) {
            isSelectMode = false
            selectedTrackIds = emptyList()
        } else {
            activeFolderId = activeFolder?.parentFolderId
        }
    }

    val podcastTracks = remember(audioTracks, videoPodcastTracks, podcastResumeStates) {
        val audioPods = audioTracks.filter { it.isPodcast }
        CanonicalMediaIdentity.deduplicateTracks(audioPods + videoPodcastTracks)
            .sortedWith(
                compareByDescending<AudioTrackItem> { tr ->
                    maxOf(tr.lastPlayedAtMs, podcastResumeStates[tr.id]?.updatedAtMs ?: 0L)
                }
                    .thenByDescending { it.createdAtMs }
                    .thenBy { it.title.lowercase() },
            )
    }

    val tracksByFolderKey = remember(podcastTracks) {
        podcastTracks.associateBy { AppPrivateStateStore.canonicalPodcastFolderKey(it) }
    }

    val allFolderItemKeys = remember(podcastFolders) {
        MediaFolderTree.allReferencedItemKeys(podcastFolders)
    }

    val q = searchQuery.trim()
    val matchesQuery: (AudioTrackItem) -> Boolean = { tr ->
        q.isBlank() ||
            tr.title.contains(q, ignoreCase = true) ||
            tr.artist.orEmpty().contains(q, ignoreCase = true) ||
            tr.album.orEmpty().contains(q, ignoreCase = true) ||
            tr.folderLabel.orEmpty().contains(q, ignoreCase = true)
    }

    val displayedFolders = remember(podcastFolders, activeFolder?.id, tracksByFolderKey, q) {
        if (q.isBlank()) {
            MediaFolderTree.childrenOf(podcastFolders, activeFolder?.id)
        } else {
            podcastFolders.filter { folder ->
                folder.name.contains(q, ignoreCase = true) ||
                    folder.itemKeys.any { key -> tracksByFolderKey[key]?.let(matchesQuery) == true }
            }
        }
    }

    val displayedPodcasts = remember(podcastTracks, q) {
        if (q.isBlank()) podcastTracks else podcastTracks.filter(matchesQuery)
    }

    val ungroupedPodcasts = remember(displayedPodcasts, allFolderItemKeys, q) {
        if (q.isNotBlank()) {
            displayedPodcasts
        } else {
            displayedPodcasts.filter { AppPrivateStateStore.canonicalPodcastFolderKey(it) !in allFolderItemKeys }
        }
    }

    val folderEpisodes = remember(activeFolder, tracksByFolderKey, q) {
        if (activeFolder == null) {
            emptyList()
        } else {
            activeFolder.itemKeys
                .mapNotNull { key -> tracksByFolderKey[key] }
                .filter(matchesQuery)
        }
    }

    fun playFolderSafely(episodes: List<AudioTrackItem>, startTrack: AudioTrackItem? = null) {
        if (episodes.isEmpty()) {
            Toast.makeText(context, "Folder is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val target = startTrack ?: episodes.first()
        if (target.isVideo) {
            val packId = target.packId
            if (!packId.isNullOrBlank()) {
                onPlayVideoPodcast(packId)
            } else {
                Toast.makeText(context, "Cannot open video episode", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val audioQueue = episodes.filterNot { it.isVideo }
        if (audioQueue.isNotEmpty()) {
            onPlayTrack(target, audioQueue)
        }
    }

    val accent = SubcolabColors.AccentPodcasts
    var showAddMenu by remember { mutableStateOf(false) }
    val podcastPickerLauncher = rememberLauncherForActivityResult(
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
            onImportPodcastUris(uris, activeFolder?.id)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search Bar + Compact + (Add Podcast / New Folder) Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search podcasts, host, or show...", fontSize = 12.sp, maxLines = 1) },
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
                    focusedBorderColor = accent,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            Box {
                Surface(
                    onClick = { showAddMenu = true },
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add podcast or folder",
                            tint = accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showAddMenu,
                    onDismissRequest = { showAddMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Add Podcast") },
                        leadingIcon = { Icon(Icons.Rounded.Podcasts, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showAddMenu = false
                            podcastPickerLauncher.launch(arrayOf("audio/*", "video/*"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("New Folder") },
                        leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showAddMenu = false
                            showNewFolderDialog = true
                        },
                    )
                }
            }
        }

        // Header Toolbar: Folder Back / Episode Count + Speed Toggle
        if (activeFolder != null) {
            val allInFolder = activeFolder.itemKeys.distinct().mapNotNull { tracksByFolderKey[it] }.distinctBy { it.id }
            val audioCnt = allInFolder.count { !it.isVideo }
            val videoCnt = allInFolder.count { it.isVideo }
            val breakdown = buildFolderBreakdownLabel(allInFolder.size, audioCnt, videoCnt)
            Surface(
                color = SubcolabColors.SurfaceDark,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        IconButton(
                            onClick = { activeFolderId = activeFolder.parentFolderId },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = SubcolabColors.TextPrimary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = breadcrumbPath.ifBlank { activeFolder.name },
                                color = SubcolabColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                lineHeight = 19.sp,
                                softWrap = true,
                            )
                            Text(
                                text = breakdown,
                                color = SubcolabColors.TextSecondary,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = { playFolderSafely(allInFolder) },
                            enabled = allInFolder.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Play All", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { addEpisodesFolderTarget = activeFolder },
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Episodes", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        color = accent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Podcasts,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "${displayedPodcasts.size}",
                                color = accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            if (isSelectMode) {
                                isSelectMode = false
                                selectedTrackIds = emptyList()
                            } else {
                                isSelectMode = true
                            }
                        },
                        border = BorderStroke(1.dp, if (isSelectMode) SubcolabColors.DangerRed.copy(alpha = 0.55f) else SubcolabColors.GpuCyan.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp),
                        modifier = Modifier.height(30.dp),
                    ) {
                        Icon(
                            imageVector = if (isSelectMode) Icons.Default.Close else Icons.Default.SelectAll,
                            contentDescription = "Select",
                            tint = if (isSelectMode) SubcolabColors.DangerRed else SubcolabColors.GpuCyan,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = if (isSelectMode) "Cancel" else "Select",
                            color = if (isSelectMode) SubcolabColors.DangerRed else SubcolabColors.GpuCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // Independent Podcast Speed Toggle Pill (1.0x / 1.25x / 1.5x / 2.0x)
                val currentIdx = PODCAST_SPEED_OPTIONS.indexOfFirst { abs(it - podcastPlaybackSpeed) < 0.05f }
                val nextSpeed = PODCAST_SPEED_OPTIONS[((if (currentIdx >= 0) currentIdx else 0) + 1) % PODCAST_SPEED_OPTIONS.size]
                val speedLabel = formatPodcastSpeedLabel(podcastPlaybackSpeed)
                Surface(
                    onClick = { onSetPodcastSpeed(nextSpeed) },
                    color = if (abs(podcastPlaybackSpeed - 1.0f) > 0.05f) accent.copy(alpha = 0.18f) else SubcolabColors.SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (abs(podcastPlaybackSpeed - 1.0f) > 0.05f) accent.copy(alpha = 0.6f) else SubcolabColors.BorderSubtle,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = "Podcast playback speed",
                            tint = if (abs(podcastPlaybackSpeed - 1.0f) > 0.05f) accent else SubcolabColors.TextPrimary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = speedLabel,
                            color = if (abs(podcastPlaybackSpeed - 1.0f) > 0.05f) accent else SubcolabColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = audioScanStatus.isScanning,
            onRefresh = onRescanAudio,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isFolderView = activeFolder != null
            val currentList = if (isFolderView) folderEpisodes else ungroupedPodcasts
            val showEmptyRoot = !isFolderView && displayedFolders.isEmpty() && currentList.isEmpty()

            if (showEmptyRoot) {
                EmptyPodcastsPlaceholder(
                    isSearchFiltered = q.isNotBlank(),
                    onBrowseAudioTab = onBrowseAudioTab,
                )
            } else if (isFolderView && displayedFolders.isEmpty() && currentList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = accent.copy(alpha = 0.7f),
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            text = if (q.isNotBlank()) "No matching episodes in this folder" else "No episodes in this folder yet",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                        if (q.isBlank()) {
                            OutlinedButton(
                                onClick = { addEpisodesFolderTarget = activeFolder },
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Episodes", color = accent, fontSize = 12.sp)
                            }
                        }
                    }
                }
            } else {
                val contextAudioQueue = remember(isFolderView, folderEpisodes, displayedPodcasts) {
                    if (isFolderView) folderEpisodes.filterNot { it.isVideo } else displayedPodcasts.filterNot { it.isVideo }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (displayedFolders.isNotEmpty()) {
                        items(displayedFolders, key = { "folder:${it.id}" }) { folder ->
                            val folderItems = folder.itemKeys.mapNotNull { tracksByFolderKey[it] }
                            val subCount = remember(podcastFolders, folder.id) {
                                MediaFolderTree.childrenOf(podcastFolders, folder.id).size
                            }
                            PodcastFolderCard(
                                folder = folder,
                                episodes = folderItems,
                                subfolderCount = subCount,
                                accentColor = accent,
                                onOpenFolder = { activeFolderId = folder.id },
                                onPlayFolder = { playFolderSafely(folderItems) },
                                onRenameFolder = { renameFolderTarget = folder },
                                onMoveFolder = { moveFolderTarget = folder },
                                onDeleteFolder = { deleteFolderTarget = folder },
                            )
                        }
                        if (currentList.isNotEmpty()) {
                            item(key = "ungrouped_header") {
                                Text(
                                    text = when {
                                        q.isNotBlank() -> "Matching Episodes"
                                        isFolderView -> "Episodes"
                                        else -> "Ungrouped Episodes"
                                    },
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 2.dp, top = 4.dp),
                                )
                            }
                        }
                    }

                    items(currentList, key = { it.id }) { track ->
                        val trackQueueKey = MusicPlaybackController.canonicalQueueKey(track)
                        val isCurrent = musicState.currentTrack?.let {
                            MusicPlaybackController.canonicalQueueKey(it) == trackQueueKey
                        } == true
                        val isPlaying = isCurrent && musicState.isPlaying
                        val isSelected = track.id in selectedTrackIds
                        val resumeState = podcastResumeStates[track.id]
                        val savedPosMs = podcastPositionsMs[track.id] ?: track.resumePositionMs

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isSelectMode) {
                                IconButton(
                                    onClick = {
                                        selectedTrackIds = if (isSelected) selectedTrackIds - track.id else selectedTrackIds + track.id
                                    },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                        contentDescription = if (isSelected) "Selected" else "Not selected",
                                        tint = if (isSelected) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                PodcastEpisodeCard(
                                    track = track,
                                    resumeState = resumeState,
                                    savedPositionMs = savedPosMs,
                                    isCurrent = isCurrent,
                                    isPlaying = isPlaying,
                                    activeTrackDurationMs = if (isCurrent) musicState.durationMs else 0L,
                                    livePositionMsFlow = if (isCurrent) livePositionMsFlow else null,
                                    fallbackLivePositionMs = if (isCurrent) musicState.positionMs else savedPosMs,
                                    isDownloadJobRunning = isDownloadJobRunning,
                                    activeRunningPackId = activeRunningPackId,
                                    accentColor = accent,
                                    isInsideFolder = activeFolder != null,
                                    onPrimaryAction = {
                                        if (isSelectMode) {
                                            selectedTrackIds = if (isSelected) selectedTrackIds - track.id else selectedTrackIds + track.id
                                        } else if (track.isVideo) {
                                            track.packId?.let { onPlayVideoPodcast(it) }
                                        } else if (isCurrent) {
                                            onTogglePlayPause()
                                        } else {
                                            onPlayTrack(track, contextAudioQueue)
                                        }
                                    },
                                    onOpenCard = {
                                        if (isSelectMode) {
                                            selectedTrackIds = if (isSelected) selectedTrackIds - track.id else selectedTrackIds + track.id
                                        } else if (track.isVideo) {
                                            track.packId?.let { onPlayVideoPodcast(it) }
                                        } else if (isCurrent) {
                                            onOpenNowPlayingSheet(0)
                                        } else {
                                            onPlayTrack(track, contextAudioQueue)
                                        }
                                    },
                                    onAddToFolder = { addToFolderTarget = track },
                                    onRemoveFromFolder = {
                                        val fid = activeFolder?.id ?: return@PodcastEpisodeCard
                                        val key = AppPrivateStateStore.canonicalPodcastFolderKey(track)
                                        onRemoveItemFromPodcastFolder(fid, key)
                                        Toast.makeText(context, "Removed from \"${activeFolder.name}\"", Toast.LENGTH_SHORT).show()
                                    },
                            onOpenInFfmpegEditor = { onOpenInFfmpegEditor(track) },
                            onPlayNext = {
                                val resolved = MusicPlaybackController.resolveGlobalPodcastTrack(trackQueueKey, podcastTracks) ?: track
                                val alreadyPlaying = musicState.isActiveSession &&
                                    musicState.currentTrack?.let {
                                        MusicPlaybackController.canonicalQueueKey(it) == MusicPlaybackController.canonicalQueueKey(resolved)
                                    } == true
                                onPlayNext(resolved)
                                val msg = if (alreadyPlaying) "Already playing" else "Playing next: ${resolved.title}"
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            onAddToQueue = {
                                val resolved = MusicPlaybackController.resolveGlobalPodcastTrack(trackQueueKey, podcastTracks) ?: track
                                val alreadyPlaying = musicState.isActiveSession &&
                                    musicState.currentTrack?.let {
                                        MusicPlaybackController.canonicalQueueKey(it) == MusicPlaybackController.canonicalQueueKey(resolved)
                                    } == true
                                val alreadyInQueue = musicState.queue.any {
                                    MusicPlaybackController.canonicalQueueKey(it) == MusicPlaybackController.canonicalQueueKey(resolved)
                                }
                                onAddToQueue(resolved)
                                val msg = when {
                                    alreadyPlaying -> "Already playing"
                                    alreadyInQueue -> "Already in Up Next: ${resolved.title}"
                                    else -> "Added to Up Next: ${resolved.title}"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            onMarkAsPlayed = {
                                onMarkAsPlayed(track)
                                Toast.makeText(context, "Marked as played", Toast.LENGTH_SHORT).show()
                            },
                            onResetProgress = {
                                onResetProgress(track)
                                Toast.makeText(context, "Progress reset", Toast.LENGTH_SHORT).show()
                            },
                            onViewLyrics = {
                                if (isCurrent) {
                                    onOpenNowPlayingSheet(1)
                                } else {
                                    lyricsDialogTrack = track
                                }
                            },
                            onRemoveFromPodcasts = {
                                onRemoveFromPodcasts(track)
                                val msg = if (track.isVideo) "Removed from Podcasts (file kept in Videos)" else "Moved back to Audio library"
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            onHideTrack = {
                                onHideTrack(track)
                                Toast.makeText(context, "Hidden from SUBCOLAB", Toast.LENGTH_SHORT).show()
                            },
                            onDownloadVideo = {
                                val err = onDownloadVideoForPack(track.packId)
                                if (err != null) {
                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                } else {
                                    Toast.makeText(context, "Downloading video to Videos tab...", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onCopyLink = {
                                track.sourceUrl?.let { url ->
                                    clipboard.setText(AnnotatedString(url))
                                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onEditMetadata = { metadataDialogTrack = track },
                            onShowTrackInfo = { trackInfoDialogTarget = track },
                            onDelete = { deleteTargetTrack = track },
                        )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(76.dp)) }
                }
            }
        }

        if (isSelectMode && selectedTrackIds.isNotEmpty()) {
            val selectedTracks = remember(selectedTrackIds, podcastTracks) {
                val byId = podcastTracks.associateBy { it.id }
                selectedTrackIds.mapNotNull { byId[it] }
            }
            val hasMixedMedia = selectedTracks.any { it.isVideo } && selectedTracks.any { !it.isVideo }
            Surface(
                color = SubcolabColors.SurfaceDark,
                tonalElevation = 6.dp,
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${selectedTracks.size} selected",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = SubcolabColors.TextPrimary,
                        )
                        if (hasMixedMedia) {
                            Text(
                                text = "Select all audio or all video to merge",
                                fontSize = 10.5.sp,
                                color = SubcolabColors.DangerRed,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            if (selectedTracks.isNotEmpty()) {
                                multiMoveTargets = selectedTracks
                            }
                        },
                        enabled = selectedTracks.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("Move to…", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            if (hasMixedMedia) {
                                Toast.makeText(context, "Cannot merge mixed audio and video items.", Toast.LENGTH_SHORT).show()
                            } else {
                                onOpenMultipleInFfmpegEditor(selectedTracks)
                                isSelectMode = false
                                selectedTrackIds = emptyList()
                            }
                        },
                        enabled = selectedTracks.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SagePrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("FFmpeg", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (multiMoveTargets.isNotEmpty()) {
        val targets = multiMoveTargets
        val allVideo = targets.all { it.isVideo }
        val kind = if (allVideo) MoveItemKind.VIDEO else MoveItemKind.AUDIO
        MoveToDialog(
            title = "Move to…",
            subtitle = "${targets.size} selected item(s)",
            itemKind = kind,
            initialTab = MoveDestinationTab.PODCASTS,
            initialFolderId = activeFolder?.id,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            accentColor = accent,
            onDismiss = { multiMoveTargets = emptyList() },
            onCreateFolder = { tab, folderName, parentId ->
                when (tab) {
                    MoveDestinationTab.PODCASTS -> onCreatePodcastFolder(folderName, emptyList(), parentId)
                    MoveDestinationTab.VIDEOS -> onCreateVideoFolder(folderName, emptyList(), parentId)
                    MoveDestinationTab.AUDIO -> null
                }
            },
            onConfirm = { targetTab, targetFolderId ->
                targets.forEach { tr -> onMoveTrackToDestination(tr, targetTab, targetFolderId) }
                multiMoveTargets = emptyList()
                isSelectMode = false
                selectedTrackIds = emptyList()
                Toast.makeText(context, "Moved ${targets.size} item(s)", Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showNewFolderDialog) {
        PodcastFolderNameDialog(
            title = if (activeFolder != null) "New Subfolder in \"${activeFolder.name}\"" else "New Podcast Folder",
            initialName = "",
            confirmLabel = "Create",
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                val created = onCreatePodcastFolder(name, emptyList(), activeFolder?.id)
                if (created != null) {
                    showNewFolderDialog = false
                    Toast.makeText(context, "Created folder \"${created.name}\"", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Folder name cannot be blank", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    renameFolderTarget?.let { target ->
        PodcastFolderNameDialog(
            title = "Rename Folder",
            initialName = target.name,
            confirmLabel = "Save",
            onDismiss = { renameFolderTarget = null },
            onConfirm = { name ->
                if (onRenamePodcastFolder(target.id, name)) {
                    renameFolderTarget = null
                    Toast.makeText(context, "Renamed to \"${name.trim()}\"", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Folder name cannot be blank", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    moveFolderTarget?.let { target ->
        MoveToDialog(
            title = "Move to…",
            subtitle = "Folder: ${target.name}",
            itemKind = MoveItemKind.PODCAST_FOLDER,
            initialTab = MoveDestinationTab.PODCASTS,
            initialFolderId = target.parentFolderId,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            movingFolderId = target.id,
            accentColor = accent,
            onDismiss = { moveFolderTarget = null },
            onCreateFolder = { tab, folderName, parentId ->
                if (tab == MoveDestinationTab.PODCASTS) onCreatePodcastFolder(folderName, emptyList(), parentId)
                else null
            },
            onConfirm = { _, newParentId ->
                val ok = onMovePodcastFolder(target.id, newParentId)
                moveFolderTarget = null
                if (ok) {
                    val destLabel = newParentId?.let { MediaFolderTree.breadcrumbLabel(podcastFolders, it) } ?: "Root"
                    Toast.makeText(context, "Moved \"${target.name}\" to $destLabel", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Cannot move a folder inside itself or its subfolder.", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    deleteFolderTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Delete Folder?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Only the folder \"${target.name}\" will be removed. Child folders and episodes move up to its parent level, and all media files stay safe on your device.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 12.5.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val nextParent = target.parentFolderId
                        onDeletePodcastFolder(target.id)
                        if (activeFolderId == target.id) activeFolderId = nextParent
                        deleteFolderTarget = null
                        Toast.makeText(context, "Folder removed", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Text("Delete Folder", color = SubcolabColors.DangerRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolderTarget = null }) { Text("Cancel") }
            },
        )
    }

    addToFolderTarget?.let { track ->
        val itemKey = AppPrivateStateStore.canonicalPodcastFolderKey(track)
        val currentFolderId = podcastFolders.firstOrNull { itemKey in it.itemKeys }?.id
        MoveToDialog(
            title = "Move to…",
            subtitle = track.title,
            itemKind = if (track.isVideo) MoveItemKind.VIDEO else MoveItemKind.AUDIO,
            initialTab = MoveDestinationTab.PODCASTS,
            initialFolderId = currentFolderId,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            accentColor = accent,
            onDismiss = { addToFolderTarget = null },
            onCreateFolder = { tab, folderName, parentId ->
                when (tab) {
                    MoveDestinationTab.PODCASTS -> onCreatePodcastFolder(folderName, emptyList(), parentId)
                    MoveDestinationTab.VIDEOS -> onCreateVideoFolder(folderName, emptyList(), parentId)
                    MoveDestinationTab.AUDIO -> null
                }
            },
            onConfirm = { targetTab, targetFolderId ->
                onMoveTrackToDestination(track, targetTab, targetFolderId)
                addToFolderTarget = null
                val destLabel = when (targetTab) {
                    MoveDestinationTab.AUDIO -> "Audio"
                    MoveDestinationTab.VIDEOS -> targetFolderId?.let { id -> videoFolders.firstOrNull { it.id == id }?.name }?.let { "Videos / $it" } ?: "Videos"
                    MoveDestinationTab.PODCASTS -> targetFolderId?.let { id -> podcastFolders.firstOrNull { it.id == id }?.name }?.let { "Podcasts / $it" } ?: "Podcasts"
                }
                Toast.makeText(context, "Moved to $destLabel", Toast.LENGTH_SHORT).show()
            },
        )
    }

    addEpisodesFolderTarget?.let { folder ->
        AddEpisodesToFolderPickerDialog(
            folder = folder,
            allEpisodes = podcastTracks,
            accentColor = accent,
            onDismiss = { addEpisodesFolderTarget = null },
            onAddSelected = { selectedKeys ->
                onAddItemsToPodcastFolder(folder.id, selectedKeys)
                addEpisodesFolderTarget = null
                Toast.makeText(context, "Added ${selectedKeys.size} episode(s)", Toast.LENGTH_SHORT).show()
            },
        )
    }

    metadataDialogTrack?.let { targetTrack ->
        EditAudioMetadataDialog(
            track = targetTrack,
            onDismiss = { metadataDialogTrack = null },
            onConfirmSave = { title, artist, album, year, renameFile ->
                val ok = onEditTrackMetadata(targetTrack, title, artist, album, year, renameFile)
                if (ok) {
                    Toast.makeText(context, "Updated metadata for \"$title\"", Toast.LENGTH_SHORT).show()
                    metadataDialogTrack = null
                } else {
                    Toast.makeText(context, "Title cannot be blank", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    trackInfoDialogTarget?.let { target ->
        PodcastTrackInfoDialog(
            track = target,
            resumeState = podcastResumeStates[target.id],
            savedPositionMs = podcastPositionsMs[target.id] ?: target.resumePositionMs,
            onDismiss = { trackInfoDialogTarget = null },
        )
    }

    deleteTargetTrack?.let { targetTrack ->
        DeleteAudioTrackDialog(
            track = targetTrack,
            onDismiss = { deleteTargetTrack = null },
            onConfirmDelete = { alsoDeleteFromStorage ->
                deleteTargetTrack = null
                onDeleteTrack(targetTrack, alsoDeleteFromStorage)
            },
        )
    }

    lyricsDialogTrack?.let { target ->
        val lyricsState = trackLyricsStates[target.id] ?: TrackLyricsState(trackId = target.id)
        TrackLyricsDialog(
            track = target,
            lyricsState = lyricsState,
            onDismiss = { lyricsDialogTrack = null },
            onResolveLyricsQuery = onResolveLyricsQuery,
            onLoadTrackLyricsState = onLoadTrackLyricsState,
            onSearchLyricsOnline = onSearchLyricsOnline,
            onSetActiveLyricsVariant = onSetActiveLyricsVariant,
            onGenerateWhisperLyrics = onGenerateWhisperLyrics,
            onStopWhisperLyrics = onStopWhisperLyrics,
            onDeleteTrackLyrics = onDeleteTrackLyrics,
            onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
            transcriptFontFamily = transcriptFontFamily,
            transcriptTextSizeSp = transcriptTextSizeSp,
            onSetTranscriptFontFamily = onSetTranscriptFontFamily,
            onSetTranscriptTextSizeSp = onSetTranscriptTextSizeSp,
            onExportTranscriptTxt = onExportTranscriptTxt,
        )
    }
}

private fun buildFolderBreakdownLabel(total: Int, audioCount: Int, videoCount: Int): String {
    val epWord = "$total episode${if (total == 1) "" else "s"}"
    val parts = buildList {
        if (audioCount > 0) add("$audioCount audio")
        if (videoCount > 0) add("$videoCount video")
    }
    return if (parts.isEmpty()) epWord else "$epWord • ${parts.joinToString(", ")}"
}

@Composable
private fun PodcastFolderCard(
    folder: PodcastFolder,
    episodes: List<AudioTrackItem>,
    subfolderCount: Int = 0,
    accentColor: Color,
    onOpenFolder: () -> Unit,
    onPlayFolder: () -> Unit,
    onRenameFolder: () -> Unit,
    onMoveFolder: () -> Unit,
    onDeleteFolder: () -> Unit,
) {
    var menuExpanded by remember(folder.id) { mutableStateOf(false) }
    val thumbPath = remember(episodes) { episodes.firstNotNullOfOrNull { it.coverArtPath?.takeIf(String::isNotBlank) } }
    val artBitmap = rememberCachedImageBitmap(thumbPath, maxSizePx = 220)
    val audioCnt = episodes.count { !it.isVideo }
    val videoCnt = episodes.count { it.isVideo }
    val countSummary = buildString {
        append(buildFolderBreakdownLabel(episodes.size, audioCnt, videoCnt))
        if (subfolderCount > 0) append(" • $subfolderCount subfolder${if (subfolderCount == 1) "" else "s"}")
    }

    Surface(
        onClick = onOpenFolder,
        color = SubcolabColors.SurfaceElevated.copy(alpha = 0.72f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                if (artBitmap != null) {
                    Image(
                        bitmap = artBitmap,
                        contentDescription = folder.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x44000000)),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(20.dp),
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = folder.name,
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    softWrap = true,
                )
                Text(
                    text = countSummary,
                    color = SubcolabColors.TextSecondary,
                    fontSize = 12.sp,
                )
                Text(
                    text = "Folder • Tap to open",
                    color = accentColor.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Folder options",
                        tint = SubcolabColors.TextSecondary,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Play Folder") },
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        enabled = episodes.isNotEmpty(),
                        onClick = {
                            menuExpanded = false
                            onPlayFolder()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRenameFolder()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Move to…") },
                        leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onMoveFolder()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = SubcolabColors.DangerRed) },
                        leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = SubcolabColors.DangerRed) },
                        onClick = {
                            menuExpanded = false
                            onDeleteFolder()
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun MoveFolderToParentDialog(
    folderToMove: PodcastFolder,
    allFolders: List<PodcastFolder>,
    accentColor: Color,
    onDismiss: () -> Unit,
    onMoveToParent: (String?) -> Unit,
) {
    val validTargets = remember(allFolders, folderToMove.id) {
        allFolders.filter { candidate ->
            MediaFolderTree.canMoveFolderTo(allFolders, folderToMove.id, candidate.id)
        }.sortedBy { MediaFolderTree.breadcrumbLabel(allFolders, it.id).lowercase() }
    }
    var selectedParentId by remember(folderToMove.id, folderToMove.parentFolderId) {
        mutableStateOf(folderToMove.parentFolderId)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
        title = { Text("Move \"${folderToMove.name}\"", fontWeight = FontWeight.Bold, softWrap = true) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedParentId = null }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = if (selectedParentId == null) accentColor else SubcolabColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Root (Top Level)",
                        color = if (selectedParentId == null) accentColor else SubcolabColors.TextPrimary,
                        fontWeight = if (selectedParentId == null) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 13.sp,
                    )
                }
                validTargets.forEach { target ->
                    val label = MediaFolderTree.breadcrumbLabel(allFolders, target.id)
                    val isSelected = selectedParentId == target.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedParentId = target.id }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = if (isSelected) accentColor else SubcolabColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = label,
                            color = if (isSelected) accentColor else SubcolabColors.TextPrimary,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp,
                            softWrap = true,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onMoveToParent(selectedParentId) }) {
                Text("Move", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PodcastFolderNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text("e.g. ancient_greek_and_religion") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.trim().isNotEmpty(),
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun AddToPodcastFolderDialog(
    track: AudioTrackItem,
    folders: List<PodcastFolder>,
    itemKey: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSaveSelection: (Set<String>) -> Unit,
    onCreateFolderWithItem: (String) -> Boolean,
) {
    var selectedIds by remember(folders, itemKey) {
        mutableStateOf(folders.filter { itemKey in it.itemKeys }.map { it.id }.toSet())
    }
    var newFolderName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
        title = { Text("Add to Folder", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = track.title,
                    color = SubcolabColors.TextSecondary,
                    fontSize = 11.5.sp,
                    softWrap = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it },
                        singleLine = true,
                        placeholder = { Text("+ New Folder", fontSize = 11.5.sp) },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            if (onCreateFolderWithItem(newFolderName)) {
                                newFolderName = ""
                            }
                        },
                        enabled = newFolderName.trim().isNotEmpty(),
                    ) {
                        Text("Add", color = accentColor, fontWeight = FontWeight.Bold)
                    }
                }
                if (folders.isEmpty()) {
                    Text(
                        text = "No folders yet. Create one above.",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    folders.forEach { folder ->
                        val checked = folder.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIds = if (checked) selectedIds - folder.id else selectedIds + folder.id
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { next ->
                                    selectedIds = if (next) selectedIds + folder.id else selectedIds - folder.id
                                },
                            )
                            Text(
                                text = MediaFolderTree.breadcrumbLabel(folders, folder.id),
                                color = SubcolabColors.TextPrimary,
                                fontSize = 13.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSaveSelection(selectedIds) }) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun AddEpisodesToFolderPickerDialog(
    folder: PodcastFolder,
    allEpisodes: List<AudioTrackItem>,
    accentColor: Color,
    onDismiss: () -> Unit,
    onAddSelected: (List<String>) -> Unit,
) {
    val existingKeys = remember(folder.itemKeys) { folder.itemKeys.toSet() }
    val candidates = remember(allEpisodes, existingKeys) {
        allEpisodes.filter { AppPrivateStateStore.canonicalPodcastFolderKey(it) !in existingKeys }
    }
    var pickedKeys by remember { mutableStateOf(emptySet<String>()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
        title = { Text("Add to \"${folder.name}\"", fontWeight = FontWeight.Bold, softWrap = true) },
        text = {
            if (candidates.isEmpty()) {
                Text(
                    text = "All podcast episodes are already in this folder.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 12.sp,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(candidates, key = { it.id }) { ep ->
                        val key = AppPrivateStateStore.canonicalPodcastFolderKey(ep)
                        val checked = key in pickedKeys
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pickedKeys = if (checked) pickedKeys - key else pickedKeys + key
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { next ->
                                    pickedKeys = if (next) pickedKeys + key else pickedKeys - key
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ep.title,
                                    color = SubcolabColors.TextPrimary,
                                    fontSize = 12.5.sp,
                                    softWrap = true,
                                )
                                Text(
                                    text = if (ep.isVideo) "Video" else "Audio",
                                    color = if (ep.isVideo) SubcolabColors.GpuCyan else accentColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAddSelected(pickedKeys.toList()) },
                enabled = pickedKeys.isNotEmpty(),
            ) {
                Text("Add (${pickedKeys.size})", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PodcastEpisodeCard(
    track: AudioTrackItem,
    resumeState: PodcastResumeState?,
    savedPositionMs: Long,
    isCurrent: Boolean,
    isPlaying: Boolean,
    activeTrackDurationMs: Long,
    livePositionMsFlow: StateFlow<Long>?,
    fallbackLivePositionMs: Long,
    isDownloadJobRunning: Boolean,
    activeRunningPackId: String? = null,
    accentColor: Color,
    isInsideFolder: Boolean = false,
    onPrimaryAction: () -> Unit,
    onOpenCard: () -> Unit,
    onAddToFolder: () -> Unit = {},
    onRemoveFromFolder: () -> Unit = {},
    onOpenInFfmpegEditor: () -> Unit = {},
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onMarkAsPlayed: () -> Unit,
    onResetProgress: () -> Unit,
    onViewLyrics: () -> Unit,
    onRemoveFromPodcasts: () -> Unit,
    onHideTrack: () -> Unit,
    onDownloadVideo: () -> Unit,
    onCopyLink: () -> Unit,
    onEditMetadata: () -> Unit,
    onShowTrackInfo: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember(track.id) { mutableStateOf(false) }
    val artBitmap = rememberCachedImageBitmap(track.coverArtPath, maxSizePx = 220)

    // Isolate 300ms/1s position ticks ONLY to the currently playing card
    val livePosMs = if (isCurrent && livePositionMsFlow != null) {
        livePositionMsFlow.collectAsState().value
    } else if (isCurrent) {
        fallbackLivePositionMs
    } else {
        savedPositionMs
    }

    val effectiveDurationMs = maxOf(
        track.durationMs,
        resumeState?.durationMs ?: 0L,
        if (isCurrent) activeTrackDurationMs else 0L,
    ).coerceAtLeast(0L)

    val isCompleted = (resumeState?.completed ?: track.isPodcastCompleted) && !isPlaying
    val effectivePosMs = when {
        isCurrent -> livePosMs.coerceAtLeast(0L)
        isCompleted -> effectiveDurationMs
        else -> savedPositionMs.coerceAtLeast(0L)
    }

    val progressFraction = if (effectiveDurationMs > 0L) {
        if (isCompleted) 1f else (effectivePosMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val pct = if (effectiveDurationMs > 0L) {
        (progressFraction * 100f).toInt().coerceIn(0, 100)
    } else {
        0
    }

    Surface(
        onClick = onOpenCard,
        color = if (isCurrent) accentColor.copy(alpha = 0.12f) else SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isCurrent) 1.5.dp else 1.dp,
            color = if (isCurrent) accentColor.copy(alpha = 0.72f) else SubcolabColors.BorderSubtle.copy(alpha = 0.7f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // 72dp Rounded Artwork
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (artBitmap != null) {
                        Image(
                            bitmap = artBitmap,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = if (track.isVideo) Icons.Default.Videocam else Icons.Rounded.Podcasts,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    if (track.isVideo) {
                        Surface(
                            color = Color(0xCC0B1117),
                            shape = RoundedCornerShape(5.dp),
                            border = BorderStroke(0.5.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp),
                        ) {
                            Text(
                                text = "VIDEO",
                                color = SubcolabColors.GpuCyan,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x55000000)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }

                // Title + Host / Show / Metadata + Completion Badge
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = track.title,
                            color = if (isCurrent) accentColor else SubcolabColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            lineHeight = 19.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f),
                        )

                        // Completion Badge ("Played" or "42%")
                        if (isCompleted || pct > 0) {
                            Surface(
                                color = if (isCompleted) SubcolabColors.SuccessGreen.copy(alpha = 0.16f) else accentColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isCompleted) SubcolabColors.SuccessGreen.copy(alpha = 0.45f) else accentColor.copy(alpha = 0.4f),
                                ),
                            ) {
                                Text(
                                    text = if (isCompleted) "Played" else "$pct%",
                                    color = if (isCompleted) SubcolabColors.SuccessGreen else accentColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    val hostOrShow = listOfNotNull(
                        track.artist?.takeIf { it.isNotBlank() },
                        track.album?.takeIf { it.isNotBlank() },
                    ).joinToString(" • ").ifBlank {
                        track.folderLabel?.takeIf { it.isNotBlank() } ?: "Podcast Episode"
                    }
                    Text(
                        text = hostOrShow,
                        color = SubcolabColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    val subMeta = buildList {
                        add(track.qualityLabel ?: track.ext.uppercase())
                        MediaDateFormatter.formatDurationMs(effectiveDurationMs)?.let { add(it) }
                        MediaDateFormatter.formatUploadOrAddedLabel(
                            uploadDate = track.uploadDate,
                            fallbackYear = track.year,
                            addedAtMs = track.createdAtMs,
                        )?.let { add(it) }
                        if (track.hasLyrics) add("Transcript")
                    }.joinToString(" • ")
                    Text(
                        text = subMeta,
                        color = SubcolabColors.TextSecondary.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        softWrap = true,
                    )
                }

                // 3-Dot Overflow Menu
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Episode options",
                            tint = SubcolabColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Play Next") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onPlayNext()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Add to Up Next Queue") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            },
                        )
                        if (!isCompleted) {
                            DropdownMenuItem(
                                text = { Text("Mark as Played") },
                                leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onMarkAsPlayed()
                                },
                            )
                        }
                        if (effectivePosMs > 0L || isCompleted) {
                            DropdownMenuItem(
                                text = { Text("Reset Progress") },
                                leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onResetProgress()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Move to…") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAddToFolder()
                            },
                        )
                        if (isInsideFolder) {
                            DropdownMenuItem(
                                text = { Text("Remove from Folder") },
                                leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onRemoveFromFolder()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Open in FFmpeg Editor") },
                            leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenInFfmpegEditor()
                            },
                        )
                        if (!track.isVideo) {
                            DropdownMenuItem(
                                text = { Text("View Lyrics / Transcript") },
                                leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onViewLyrics()
                                },
                            )
                        }
                        if (!track.isVideo) {
                            DropdownMenuItem(
                                text = { Text("Don't show this audio here") },
                                leadingIcon = { Icon(Icons.Default.VisibilityOff, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onHideTrack()
                                },
                            )
                        }
                        if (!track.isVideo && track.packId != null) {
                            DropdownMenuItem(
                                text = { Text("Download Video") },
                                leadingIcon = { Icon(Icons.Default.Videocam, contentDescription = null) },
                                enabled = !isDownloadJobRunning,
                                onClick = {
                                    menuExpanded = false
                                    onDownloadVideo()
                                },
                            )
                        }
                        if (!track.sourceUrl.isNullOrBlank()) {
                            DropdownMenuItem(
                                text = { Text("Copy Link") },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onCopyLink()
                                },
                            )
                        }
                        val canModifyTrack = AudioLibraryHelpers.canModifyPackDuringJob(
                            isJobRunning = isDownloadJobRunning,
                            activeRunningPackId = activeRunningPackId,
                            targetPackId = track.packId,
                        )
                        if (!track.isVideo) {
                            DropdownMenuItem(
                                text = { Text("Edit Metadata") },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                enabled = canModifyTrack,
                                onClick = {
                                    menuExpanded = false
                                    onEditMetadata()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Track Info") },
                            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onShowTrackInfo()
                            },
                        )
                        if (!track.isVideo) {
                            DropdownMenuItem(
                                text = { Text("Delete", color = SubcolabColors.DangerRed) },
                                leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = SubcolabColors.DangerRed) },
                                enabled = canModifyTrack,
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }

            // Rounded Linear Progress Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(SubcolabColors.BorderSubtle.copy(alpha = 0.45f)),
            ) {
                if (progressFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (isCompleted) SubcolabColors.SuccessGreen else accentColor),
                    )
                }
            }

            // Bottom Action Row: Elapsed & Remaining Time + Smart Play / Resume / Pause Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val timeSummary = buildPodcastTimeSummary(
                    positionMs = effectivePosMs,
                    durationMs = effectiveDurationMs,
                    isCompleted = isCompleted,
                )
                Text(
                    text = timeSummary,
                    color = if (isCurrent) accentColor else SubcolabColors.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Spacer(modifier = Modifier.width(10.dp))

                val (btnLabel, btnIcon, isActiveStyle) = when {
                    isPlaying -> Triple("Pause", Icons.Rounded.Pause, true)
                    effectivePosMs > 0L && !isCompleted -> Triple("Resume", Icons.Rounded.PlayArrow, isCurrent)
                    else -> Triple("Play", Icons.Rounded.PlayArrow, false)
                }

                Button(
                    onClick = onPrimaryAction,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isActiveStyle) accentColor else SubcolabColors.SurfaceElevated,
                        contentColor = if (isActiveStyle) Color.White else accentColor,
                    ),
                    border = if (isActiveStyle) null else BorderStroke(1.dp, accentColor.copy(alpha = 0.5f)),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(
                        imageVector = btnIcon,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = btnLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyPodcastsPlaceholder(
    isSearchFiltered: Boolean,
    onBrowseAudioTab: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = SubcolabColors.AccentPodcasts.copy(alpha = 0.16f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Podcasts,
                        contentDescription = null,
                        tint = SubcolabColors.AccentPodcasts,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Text(
                text = if (isSearchFiltered) "No Matching Podcasts" else "No Podcasts Yet",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (isSearchFiltered) {
                    "Try a different search term or clear the search box."
                } else {
                    "Use the 3-dot menu on any track in Audio or Video in Videos -> Move to Podcasts. Episodes track resume positions automatically."
                },
                fontSize = 12.sp,
                color = SubcolabColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (!isSearchFiltered) {
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onBrowseAudioTab,
                    border = BorderStroke(1.dp, SubcolabColors.AccentPodcasts.copy(alpha = 0.6f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = SubcolabColors.AccentPodcasts,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Browse Audio",
                        color = SubcolabColors.AccentPodcasts,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun PodcastTrackInfoDialog(
    track: AudioTrackItem,
    resumeState: PodcastResumeState?,
    savedPositionMs: Long,
    onDismiss: () -> Unit,
) {
    val effectiveDur = maxOf(track.durationMs, resumeState?.durationMs ?: 0L).coerceAtLeast(0L)
    val isCompleted = resumeState?.completed ?: track.isPodcastCompleted
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
        title = { Text("Episode Info", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InfoRow("Title", track.title)
                track.artist?.takeIf { it.isNotBlank() }?.let { InfoRow("Host / Artist", it) }
                track.album?.takeIf { it.isNotBlank() }?.let { InfoRow("Show / Album", it) }
                val displayDate = MediaDateFormatter.formatDisplayDate(track.uploadDate)
                    ?: track.year?.takeIf { it.isNotBlank() }
                if (displayDate != null) {
                    InfoRow("Upload Date", displayDate)
                } else {
                    MediaDateFormatter.formatAddedDateLabel(track.createdAtMs)?.let { addedLbl ->
                        InfoRow("Date", addedLbl)
                    }
                }
                InfoRow("Format", track.qualityLabel ?: track.ext.uppercase())
                if (effectiveDur > 0L) {
                    InfoRow("Duration", formatPodcastDurationMs(effectiveDur))
                }
                InfoRow(
                    "Status",
                    when {
                        isCompleted -> "Played (completed)"
                        savedPositionMs > 0L -> "In progress at ${formatPodcastDurationMs(savedPositionMs)}"
                        else -> "Unplayed"
                    },
                )
                track.folderLabel?.takeIf { it.isNotBlank() }?.let { InfoRow("Folder", it) }
                InfoRow("Location", track.filePath ?: track.uriString)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            color = SubcolabColors.TextSecondary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            color = SubcolabColors.TextPrimary,
            fontSize = 12.sp,
        )
    }
}

internal fun buildPodcastTimeSummary(
    positionMs: Long,
    durationMs: Long,
    isCompleted: Boolean,
): String {
    if (durationMs <= 0L) {
        return when {
            isCompleted -> "Played"
            positionMs > 0L -> "${formatPodcastDurationMs(positionMs)} elapsed"
            else -> "Ready to play"
        }
    }
    if (isCompleted) {
        return "Played • ${formatPodcastDurationMs(durationMs)}"
    }
    val clampedPos = positionMs.coerceIn(0L, durationMs)
    if (clampedPos <= 0L) {
        return "0:00 • ${formatPodcastDurationMs(durationMs)} left"
    }
    val remaining = (durationMs - clampedPos).coerceAtLeast(0L)
    return "${formatPodcastDurationMs(clampedPos)} • ${formatPodcastDurationMs(remaining)} left"
}

internal fun formatPodcastDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}

internal fun formatPodcastSpeedLabel(speed: Float): String = PlaybackSpeedOptions.format(speed)
