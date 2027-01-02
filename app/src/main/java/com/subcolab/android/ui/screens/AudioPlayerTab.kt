package com.subcolab.android.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.subcolab.android.R
import com.subcolab.android.SubcolabApp
import com.subcolab.android.ui.components.DirectSpeedPickerPill
import com.subcolab.android.media.ExtractedTrackQuery
import com.subcolab.android.media.LyricsResolver
import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioMediaOrigin
import com.subcolab.android.model.AudioPlaylist
import com.subcolab.android.model.AudioScanStatus
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.AudiobookEngineHelpers
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.MoveItemKind
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.PlaybackSpeedOptions
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.RepeatMode
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.model.TranscriptFontFamily
import com.subcolab.android.model.TranscriptHelpers
import com.subcolab.android.model.TranscriptParagraph
import com.subcolab.android.ui.components.MoveToDialog
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.util.rememberCachedImageBitmap
import com.subcolab.android.player.MusicPlaybackController
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

@Stable
class AudioTabUiState {
    var searchQuery by mutableStateOf("")
    var selectedFolderKey by mutableStateOf<String?>(null)
    var selectedPlaylistId by mutableStateOf<String?>(null)
    var selectedArtistKey by mutableStateOf<String?>(null)
    var isSelectMode by mutableStateOf(false)
    var selectedTrackIds by mutableStateOf<List<String>>(emptyList())

    var showCreatePlaylistDialog by mutableStateOf(false)
    var renameTargetPlaylist by mutableStateOf<AudioPlaylist?>(null)
    var playlistMenuTarget by mutableStateOf<AudioPlaylist?>(null)
    var addTrackToPlaylistTarget by mutableStateOf<AudioTrackItem?>(null)
    var addSongsTargetPlaylist by mutableStateOf<AudioPlaylist?>(null)
    var lyricsDialogTrack by mutableStateOf<AudioTrackItem?>(null)
    var metadataDialogTrack by mutableStateOf<AudioTrackItem?>(null)
    var deleteTargetTrack by mutableStateOf<AudioTrackItem?>(null)
    var moveTargetTracks by mutableStateOf<List<AudioTrackItem>>(emptyList())

    private val listStates: Map<AudioBrowseMode, LazyListState> =
        AudioBrowseMode.entries.associateWith { LazyListState() }

    fun listStateFor(mode: AudioBrowseMode): LazyListState =
        listStates[mode] ?: LazyListState()

    fun clearDrillDown() {
        selectedFolderKey = null
        selectedPlaylistId = null
        selectedArtistKey = null
    }

    fun clearSelection() {
        isSelectMode = false
        selectedTrackIds = emptyList()
    }
}

@Composable
fun rememberAudioTabUiState(): AudioTabUiState = remember { AudioTabUiState() }

@Composable
@ReadOnlyComposable
private fun audioSubTabAccent(mode: AudioBrowseMode): Color = when (mode) {
    AudioBrowseMode.RECENT -> SubcolabColors.AccentRecent
    AudioBrowseMode.ALL_SONGS -> SubcolabColors.AccentAudio
    AudioBrowseMode.FOLDERS -> SubcolabColors.AccentFolders
    AudioBrowseMode.PLAYLISTS -> SubcolabColors.AccentPlaylists
    AudioBrowseMode.ARTISTS -> SubcolabColors.AccentArtists
}

/**
 * Shared stationary Audio header (Search bar + 5-tab bar) positioned above the unified
 * `HorizontalPager`. Stays locked while sliding between `Audio` sub-tabs and slides in
 * lockstep with `Audio(RECENT)` during the `Podcasts <-> Audio(RECENT)` boundary drag.
 */
@Composable
fun AudioSubTabHeader(
    uiState: AudioTabUiState,
    continuousSubTabIndex: Float,
    onSelectSubTab: (AudioBrowseMode) -> Unit,
    modifier: Modifier = Modifier,
    onAddMusicClick: (() -> Unit)? = null,
) {
    val modes = AudioBrowseMode.entries
    val count = modes.size
    val clampedIdx = continuousSubTabIndex.coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
    val floorIdx = clampedIdx.toInt().coerceIn(0, (count - 1).coerceAtLeast(0))
    val ceilIdx = (floorIdx + 1).coerceIn(0, (count - 1).coerceAtLeast(0))
    val frac = (clampedIdx - floorIdx).coerceIn(0f, 1f)
    val activeAccent = lerp(audioSubTabAccent(modes[floorIdx]), audioSubTabAccent(modes[ceilIdx]), frac)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SubcolabColors.Obsidian),
    ) {
        // Bar 1: Always-Visible Clean Search Bar with Permanent Clear (X) Button + Compact + Add Music Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = { uiState.searchQuery = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search songs, artist, folder, or playlist...", fontSize = 12.sp, maxLines = 1) },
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
                        onClick = { uiState.searchQuery = "" },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = if (uiState.searchQuery.isNotEmpty()) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.55f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = activeAccent,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            if (onAddMusicClick != null) {
                Surface(
                    onClick = onAddMusicClick,
                    shape = RoundedCornerShape(10.dp),
                    color = activeAccent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.42f)),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add music",
                            tint = activeAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // Bar 2: Non-Scrolling Single-Screen 5-Tab Row with Continuous Gliding Indicator
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            val gap = 4.dp
            val itemWidth = (maxWidth - gap * (count - 1)) / count
            Box(modifier = Modifier.fillMaxWidth()) {
                // Gliding active pill tracks pager offset 1:1 beneath the finger
                Box(modifier = Modifier.matchParentSize()) {
                    Surface(
                        color = activeAccent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.62f)),
                        modifier = Modifier
                            .width(itemWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                translationX = clampedIdx * (itemWidth + gap).toPx()
                            },
                    ) {}
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    modes.forEachIndexed { index, mode ->
                        val weight = (1f - kotlin.math.abs(clampedIdx - index)).coerceIn(0f, 1f)
                        val tabAccent = audioSubTabAccent(mode)
                        val tabIcon = when (mode) {
                            AudioBrowseMode.RECENT -> Icons.Rounded.History
                            AudioBrowseMode.ALL_SONGS -> Icons.Rounded.LibraryMusic
                            AudioBrowseMode.FOLDERS -> Icons.Rounded.Folder
                            AudioBrowseMode.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
                            AudioBrowseMode.ARTISTS -> Icons.Rounded.Person
                        }
                        val inactiveBgAlpha = 0.5f * (1f - weight)
                        val inactiveBorderAlpha = 0.35f * (1f - weight)
                        val contentColor = lerp(SubcolabColors.TextSecondary, tabAccent, weight)

                        Surface(
                            onClick = {
                                uiState.clearDrillDown()
                                onSelectSubTab(mode)
                            },
                            color = SubcolabColors.SurfaceElevated.copy(alpha = inactiveBgAlpha),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = 0.75.dp,
                                color = SubcolabColors.BorderSubtle.copy(alpha = inactiveBorderAlpha),
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = tabIcon,
                                    contentDescription = mode.label,
                                    tint = contentColor,
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = mode.label,
                                    color = contentColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (weight > 0.5f) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerTabContent(
    audioTracks: List<AudioTrackItem>,
    recentTracks: List<AudioTrackItem> = emptyList(),
    playlists: List<AudioPlaylist>,
    musicState: MusicPlaybackState,
    trackLyricsStates: Map<String, TrackLyricsState>,
    audioScanStatus: AudioScanStatus = AudioScanStatus(),
    isDownloadJobRunning: Boolean,
    activeRunningPackId: String? = null,
    onPlayTrack: (AudioTrackItem, List<AudioTrackItem>) -> Unit,
    onPlayAllTracks: (List<AudioTrackItem>) -> Unit,
    onPlayNext: (AudioTrackItem) -> Unit,
    onAddToQueue: (AudioTrackItem) -> Unit,
    onDownloadVideoForPack: (String?) -> String?,
    onEditTrackMetadata: (track: AudioTrackItem, title: String, artist: String?, album: String?, year: String?, renameFile: Boolean) -> Boolean = { _, _, _, _, _, _ -> false },
    onDeleteTrack: (AudioTrackItem, Boolean) -> Unit,
    onCreatePlaylist: (String, List<String>) -> AudioPlaylist?,
    onRenamePlaylist: (String, String) -> Boolean,
    onDeletePlaylist: (String) -> Unit,
    onAddTrackToPlaylist: (String, String) -> Unit,
    onAddTracksToPlaylist: (String, List<String>) -> Unit = { _, _ -> },
    onRemoveTrackFromPlaylist: (String, String) -> Unit,
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery,
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit,
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit,
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit,
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit,
    onStopWhisperLyrics: (String) -> Unit = {},
    onDeleteTrackLyrics: (AudioTrackItem) -> Unit = {},
    onAddTranslationAndTranslitToLyrics: (AudioTrackItem) -> Unit = {},
    onMoveToPodcasts: (AudioTrackItem) -> Unit = {},
    onRemoveFromPodcasts: (AudioTrackItem) -> Unit = {},
    podcastFolders: List<PodcastFolder> = emptyList(),
    videoFolders: List<PodcastFolder> = emptyList(),
    onMoveTrackToDestination: (AudioTrackItem, MoveDestinationTab, String?) -> Unit = { _, _, _ -> },
    onCreatePodcastFolder: (String, List<String>, String?) -> PodcastFolder? = { _, _, _ -> null },
    onRemoveFromRecent: (AudioTrackItem) -> Unit = {},
    onHideTrack: (AudioTrackItem) -> Unit = {},
    onToggleShuffleAndPlayAll: (List<AudioTrackItem>) -> Unit,
    onOpenNowPlayingSheet: (initialTab: Int) -> Unit,
    onOpenSettingsForFolders: () -> Unit,
    onRescanAudio: () -> Unit,
    onOpenInFfmpegEditor: (AudioTrackItem) -> Unit = {},
    onOpenMultipleInFfmpegEditor: (List<AudioTrackItem>) -> Unit = {},
    browseMode: AudioBrowseMode = AudioBrowseMode.RECENT,
    uiState: AudioTabUiState = rememberAudioTabUiState(),
    topHeaderPadding: Dp = 0.dp,
    onNavigateToMode: (AudioBrowseMode) -> Unit = {},
    manageDialogsInternally: Boolean = false,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val searchQuery = uiState.searchQuery

    val musicTracks = remember(audioTracks) { audioTracks.filter { !it.isPodcast } }
    val tracksById = remember(musicTracks) { musicTracks.associateBy { it.id } }

    val folderBuckets = remember(musicTracks) {
        val grouped = LinkedHashMap<String, MutableList<AudioTrackItem>>()
        for (track in musicTracks) {
            val folderName = track.folderLabel?.takeIf { it.isNotBlank() } ?: "Music/SUBCOLAB"
            grouped.getOrPut(folderName) { ArrayList() }.add(track)
        }
        grouped.entries
            .sortedWith(
                compareBy<Map.Entry<String, MutableList<AudioTrackItem>>> {
                    !it.key.equals("Music/SUBCOLAB", ignoreCase = true)
                }.thenBy { it.key.lowercase() },
            )
            .map { it.key to it.value.toList() }
    }

    val artistBuckets = remember(musicTracks) {
        AudioLibraryHelpers.groupTracksByArtist(musicTracks)
    }

    val selectedPlaylist = remember(playlists, uiState.selectedPlaylistId) {
        playlists.firstOrNull { it.id == uiState.selectedPlaylistId }
    }
    LaunchedEffect(playlists, selectedPlaylist) {
        if (uiState.selectedPlaylistId != null && selectedPlaylist == null) {
            uiState.selectedPlaylistId = null
        }
    }
    LaunchedEffect(folderBuckets, uiState.selectedFolderKey) {
        if (uiState.selectedFolderKey != null && folderBuckets.none { it.first == uiState.selectedFolderKey }) {
            uiState.selectedFolderKey = null
        }
    }
    LaunchedEffect(artistBuckets, uiState.selectedArtistKey) {
        if (uiState.selectedArtistKey != null && artistBuckets.none { it.first == uiState.selectedArtistKey }) {
            uiState.selectedArtistKey = null
        }
    }

    val q = searchQuery.trim()
    fun matchesSearch(track: AudioTrackItem): Boolean {
        if (q.isBlank()) return true
        return track.title.contains(q, ignoreCase = true) ||
            track.artist.orEmpty().contains(q, ignoreCase = true) ||
            track.folderLabel.orEmpty().contains(q, ignoreCase = true) ||
            track.playlistGroupName.orEmpty().contains(q, ignoreCase = true)
    }

    val activeDrillTitle: String? = when (browseMode) {
        AudioBrowseMode.RECENT -> null
        AudioBrowseMode.ALL_SONGS -> null
        AudioBrowseMode.FOLDERS -> uiState.selectedFolderKey
        AudioBrowseMode.PLAYLISTS -> selectedPlaylist?.name
        AudioBrowseMode.ARTISTS -> uiState.selectedArtistKey
    }

    val baseTrackList: List<AudioTrackItem> = when (browseMode) {
        AudioBrowseMode.RECENT -> recentTracks
        AudioBrowseMode.ALL_SONGS -> musicTracks
        AudioBrowseMode.FOLDERS -> {
            if (uiState.selectedFolderKey != null) {
                folderBuckets.firstOrNull { it.first == uiState.selectedFolderKey }?.second.orEmpty()
            } else {
                musicTracks
            }
        }
        AudioBrowseMode.PLAYLISTS -> {
            if (selectedPlaylist != null) {
                selectedPlaylist.trackIds.mapNotNull { tracksById[it] }
            } else {
                musicTracks
            }
        }
        AudioBrowseMode.ARTISTS -> {
            if (uiState.selectedArtistKey != null) {
                artistBuckets.firstOrNull { it.first == uiState.selectedArtistKey }?.second.orEmpty()
            } else {
                musicTracks
            }
        }
    }

    val displayedTracks = remember(baseTrackList, q) {
        if (q.isBlank()) baseTrackList else baseTrackList.filter(::matchesSearch)
    }

    val filteredFolderBuckets = remember(folderBuckets, q) {
        if (q.isBlank()) folderBuckets
        else folderBuckets.filter { (name, tracks) ->
            name.contains(q, ignoreCase = true) || tracks.any(::matchesSearch)
        }
    }

    val filteredArtistBuckets = remember(artistBuckets, q) {
        if (q.isBlank()) artistBuckets
        else artistBuckets.filter { (name, tracks) ->
            name.contains(q, ignoreCase = true) || tracks.any(::matchesSearch)
        }
    }

    val filteredPlaylists = remember(playlists, tracksById, q) {
        if (q.isBlank()) playlists
        else playlists.filter { pl ->
            pl.name.contains(q, ignoreCase = true) ||
                pl.trackIds.mapNotNull { tracksById[it] }.any(::matchesSearch)
        }
    }

    val isOverviewMode = when (browseMode) {
        AudioBrowseMode.RECENT -> false
        AudioBrowseMode.ALL_SONGS -> false
        AudioBrowseMode.FOLDERS -> uiState.selectedFolderKey == null
        AudioBrowseMode.PLAYLISTS -> selectedPlaylist == null
        AudioBrowseMode.ARTISTS -> uiState.selectedArtistKey == null
    }

    val activeSubTabAccent = when (browseMode) {
        AudioBrowseMode.RECENT -> SubcolabColors.AccentRecent
        AudioBrowseMode.ALL_SONGS -> SubcolabColors.AccentAudio
        AudioBrowseMode.FOLDERS -> SubcolabColors.AccentFolders
        AudioBrowseMode.PLAYLISTS -> SubcolabColors.AccentPlaylists
        AudioBrowseMode.ARTISTS -> SubcolabColors.AccentArtists
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (topHeaderPadding > 0.dp) {
            Spacer(modifier = Modifier.height(topHeaderPadding))
        }

        // Bar 3: Clean Action Toolbar (Play All | Shuffle | + Playlist | Queue)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    if (displayedTracks.isNotEmpty()) {
                        onPlayAllTracks(displayedTracks)
                    }
                },
                enabled = displayedTracks.isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SubcolabColors.SagePrimary,
                    contentColor = Color.White,
                ),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("Play All", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }

            OutlinedButton(
                onClick = {
                    if (displayedTracks.isNotEmpty()) {
                        onToggleShuffleAndPlayAll(displayedTracks)
                    }
                },
                enabled = displayedTracks.isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.65f)),
            ) {
                Icon(Icons.Default.Shuffle, contentDescription = null, tint = SubcolabColors.SagePrimary, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Shuffle (${displayedTracks.size})", color = SubcolabColors.SagePrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }

            OutlinedButton(
                onClick = { uiState.showCreatePlaylistDialog = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.6f)),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("Playlist", color = SubcolabColors.GpuCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }

            if (displayedTracks.isNotEmpty()) {
                OutlinedButton(
                    onClick = {
                        if (uiState.isSelectMode) {
                            uiState.isSelectMode = false
                            uiState.selectedTrackIds = emptyList()
                        } else {
                            uiState.isSelectMode = true
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, if (uiState.isSelectMode) SubcolabColors.BorderSubtle else SubcolabColors.GpuCyan.copy(alpha = 0.6f)),
                ) {
                    if (!uiState.isSelectMode) {
                        Icon(Icons.Default.SelectAll, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                    Text(
                        text = if (uiState.isSelectMode) "Cancel" else "Select",
                        color = if (uiState.isSelectMode) SubcolabColors.TextPrimary else SubcolabColors.GpuCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (musicState.isActiveSession) {
                OutlinedButton(
                    onClick = { onOpenNowPlayingSheet(2) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.65f)),
                ) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = SubcolabColors.SubtitleYellow, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Queue (${musicState.queue.size})", color = SubcolabColors.SubtitleYellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
        }

        // Optional Drill-Down Back Breadcrumb (when inside a Folder / Playlist / Artist)
        if (!isOverviewMode && activeDrillTitle != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            uiState.selectedFolderKey = null
                            uiState.selectedPlaylistId = null
                            uiState.selectedArtistKey = null
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = SubcolabColors.GpuCyan,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "$activeDrillTitle (${displayedTracks.size})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = SubcolabColors.GpuCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selectedPlaylist != null) {
                    Box {
                        IconButton(
                            onClick = { uiState.playlistMenuTarget = selectedPlaylist },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Manage playlist",
                                tint = SubcolabColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = uiState.playlistMenuTarget?.id == selectedPlaylist.id,
                            onDismissRequest = { uiState.playlistMenuTarget = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Add Songs") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                                onClick = {
                                    uiState.playlistMenuTarget = null
                                    uiState.addSongsTargetPlaylist = selectedPlaylist
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Play All") },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                                onClick = {
                                    uiState.playlistMenuTarget = null
                                    if (displayedTracks.isNotEmpty()) {
                                        onPlayTrack(displayedTracks.first(), displayedTracks)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Rename Playlist") },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = {
                                    uiState.playlistMenuTarget = null
                                    uiState.renameTargetPlaylist = selectedPlaylist
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Playlist", color = SubcolabColors.DangerRed) },
                                leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = SubcolabColors.DangerRed) },
                                onClick = {
                                    uiState.playlistMenuTarget = null
                                    uiState.selectedPlaylistId = null
                                    onDeletePlaylist(selectedPlaylist.id)
                                },
                            )
                        }
                    }
                }
            }
        }

        // Scrollable Body Wrapped in Material 3 PullToRefreshBox (Pull Down Slowly -> Refresh Indicator -> Rescan)
        // Horizontal drags flow straight to the unified top-level HorizontalPager with 1:1 physics.
        PullToRefreshBox(
            isRefreshing = audioScanStatus.isScanning,
            onRefresh = onRescanAudio,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                isOverviewMode && browseMode == AudioBrowseMode.FOLDERS -> {
                    if (filteredFolderBuckets.isEmpty()) {
                        EmptyAudioPlaceholder(
                            title = if (q.isNotBlank()) "No Matching Folders" else "No Audio Folders Found",
                            subtitle = "Add your device music folders in Settings or pull down to rescan Music/SUBCOLAB.",
                            showActionButtons = q.isBlank(),
                            onOpenSettingsForFolders = onOpenSettingsForFolders,
                            onRescanAudio = onRescanAudio,
                        )
                    } else {
                        LazyColumn(
                            state = uiState.listStateFor(AudioBrowseMode.FOLDERS),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(filteredFolderBuckets, key = { it.first }) { (folderName, tracks) ->
                                AudioGroupBucketRow(
                                    title = folderName,
                                    subtitle = "${tracks.size} track${if (tracks.size == 1) "" else "s"}",
                                    icon = Icons.Rounded.Folder,
                                    accentColor = SubcolabColors.AccentFolders,
                                    onOpen = { uiState.selectedFolderKey = folderName },
                                    onPlayAll = { if (tracks.isNotEmpty()) onPlayAllTracks(tracks) },
                                )
                            }
                            item { Spacer(modifier = Modifier.height(76.dp)) }
                        }
                    }
                }

                isOverviewMode && browseMode == AudioBrowseMode.PLAYLISTS -> {
                    if (filteredPlaylists.isEmpty()) {
                        EmptyAudioPlaceholder(
                            title = if (q.isNotBlank()) "No Matching Playlists" else "No Playlists Yet",
                            subtitle = "Tap + Playlist above to create one, or share a YouTube playlist URL into Audio (Music).",
                            showActionButtons = false,
                            onOpenSettingsForFolders = onOpenSettingsForFolders,
                            onRescanAudio = onRescanAudio,
                            extraActionLabel = if (q.isBlank()) "Create Playlist" else null,
                            onExtraAction = { uiState.showCreatePlaylistDialog = true },
                        )
                    } else {
                        LazyColumn(
                            state = uiState.listStateFor(AudioBrowseMode.PLAYLISTS),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(filteredPlaylists, key = { it.id }) { pl ->
                                val plTracks = pl.trackIds.mapNotNull { tracksById[it] }
                                AudioGroupBucketRow(
                                    title = pl.name,
                                    subtitle = "${plTracks.size} song${if (plTracks.size == 1) "" else "s"}",
                                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    accentColor = SubcolabColors.AccentPlaylists,
                                    onOpen = { uiState.selectedPlaylistId = pl.id },
                                    onPlayAll = { if (plTracks.isNotEmpty()) onPlayAllTracks(plTracks) },
                                )
                            }
                            item { Spacer(modifier = Modifier.height(76.dp)) }
                        }
                    }
                }

                isOverviewMode && browseMode == AudioBrowseMode.ARTISTS -> {
                    if (filteredArtistBuckets.isEmpty()) {
                        EmptyAudioPlaceholder(
                            title = if (q.isNotBlank()) "No Matching Artists" else "No Artists Yet",
                            subtitle = "Pull down to rescan Music/SUBCOLAB or add your music folders in Settings.",
                            showActionButtons = q.isBlank(),
                            onOpenSettingsForFolders = onOpenSettingsForFolders,
                            onRescanAudio = onRescanAudio,
                        )
                    } else {
                        LazyColumn(
                            state = uiState.listStateFor(AudioBrowseMode.ARTISTS),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(filteredArtistBuckets, key = { it.first }) { (artistName, tracks) ->
                                AudioGroupBucketRow(
                                    title = artistName,
                                    subtitle = "${tracks.size} track${if (tracks.size == 1) "" else "s"}",
                                    icon = Icons.Rounded.Person,
                                    accentColor = SubcolabColors.AccentArtists,
                                    onOpen = { uiState.selectedArtistKey = artistName },
                                    onPlayAll = { if (tracks.isNotEmpty()) onPlayAllTracks(tracks) },
                                )
                            }
                            item { Spacer(modifier = Modifier.height(76.dp)) }
                        }
                    }
                }

                displayedTracks.isEmpty() -> {
                    EmptyAudioPlaceholder(
                        title = when {
                            browseMode == AudioBrowseMode.RECENT && q.isNotBlank() -> "No Matching Recent Tracks"
                            browseMode == AudioBrowseMode.RECENT -> "No Recently Played Tracks"
                            selectedPlaylist != null -> "No Tracks in Playlist"
                            q.isNotBlank() -> "No Matching Tracks"
                            else -> "No Audio Tracks Yet"
                        },
                        subtitle = when {
                            browseMode == AudioBrowseMode.RECENT && q.isNotBlank() ->
                                "Try another search query or clear the search bar."
                            browseMode == AudioBrowseMode.RECENT ->
                                "Tracks you play appear here ordered from most recent. Open a track's 3-dot menu and choose Remove from Recent to clear it without deleting it from your library."
                            selectedPlaylist != null ->
                                "Tap Add Songs below or open the 3-dot menu at the top right to pick songs for this playlist."
                            else ->
                                "Share audio links -> Audio (Music), or pull down to rescan Music/SUBCOLAB & Settings folders."
                        },
                        showActionButtons = browseMode != AudioBrowseMode.RECENT && selectedPlaylist == null && q.isBlank(),
                        onOpenSettingsForFolders = onOpenSettingsForFolders,
                        onRescanAudio = onRescanAudio,
                        extraActionLabel = when {
                            browseMode == AudioBrowseMode.RECENT && q.isBlank() -> "Browse All Songs"
                            selectedPlaylist != null && musicTracks.isNotEmpty() -> "Add Songs"
                            else -> null
                        },
                        onExtraAction = when {
                            browseMode == AudioBrowseMode.RECENT && q.isBlank() -> {
                                { onNavigateToMode(AudioBrowseMode.ALL_SONGS) }
                            }
                            selectedPlaylist != null && musicTracks.isNotEmpty() -> {
                                { uiState.addSongsTargetPlaylist = selectedPlaylist }
                            }
                            else -> null
                        },
                    )
                }

                else -> {
                    val isRecentMode = browseMode == AudioBrowseMode.RECENT
                    val activeListState = if (activeDrillTitle == null) {
                        uiState.listStateFor(browseMode)
                    } else {
                        rememberLazyListState()
                    }
                    LazyColumn(
                        state = activeListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(displayedTracks, key = { it.id }) { track ->
                            val isCurrent = musicState.currentTrack?.id == track.id
                            val isSelected = track.id in uiState.selectedTrackIds
                            CompactAudioTrackRow(
                                track = track,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && musicState.isPlaying,
                                isInsidePlaylist = selectedPlaylist != null,
                                isDownloadJobRunning = isDownloadJobRunning,
                                activeRunningPackId = activeRunningPackId,
                                accentColor = activeSubTabAccent,
                                isSelectMode = uiState.isSelectMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (uiState.isSelectMode) {
                                        uiState.selectedTrackIds = if (isSelected) {
                                            uiState.selectedTrackIds - track.id
                                        } else {
                                            uiState.selectedTrackIds + track.id
                                        }
                                    } else {
                                        onPlayTrack(track, displayedTracks)
                                    }
                                },
                                onPlayNext = {
                                    val alreadyPlaying = musicState.isActiveSession &&
                                        musicState.currentTrack?.let {
                                            MusicPlaybackController.canonicalQueueKey(it) == MusicPlaybackController.canonicalQueueKey(track)
                                        } == true
                                    onPlayNext(track)
                                    val msg = if (alreadyPlaying) "Already playing" else "Playing next: ${track.title}"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                },
                                onAddToQueue = {
                                    val alreadyPlaying = musicState.isActiveSession &&
                                        musicState.currentTrack?.let {
                                            MusicPlaybackController.canonicalQueueKey(it) == MusicPlaybackController.canonicalQueueKey(track)
                                        } == true
                                    val alreadyInQueue = musicState.queue.any {
                                        MusicPlaybackController.canonicalQueueKey(it) == MusicPlaybackController.canonicalQueueKey(track)
                                    }
                                    onAddToQueue(track)
                                    val msg = when {
                                        alreadyPlaying -> "Already playing"
                                        alreadyInQueue -> "Already in Up Next: ${track.title}"
                                        else -> "Added to Up Next: ${track.title}"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                },
                                onAddToPlaylist = { uiState.addTrackToPlaylistTarget = track },
                                onRemoveFromPlaylist = {
                                    selectedPlaylist?.let { onRemoveTrackFromPlaylist(it.id, track.id) }
                                },
                                onRemoveFromRecent = if (isRecentMode) {
                                    {
                                        onRemoveFromRecent(track)
                                        Toast.makeText(context, "Removed from Recent", Toast.LENGTH_SHORT).show()
                                    }
                                } else null,
                                onViewLyrics = {
                                    if (isCurrent) {
                                        onOpenNowPlayingSheet(1)
                                    } else {
                                        uiState.lyricsDialogTrack = track
                                    }
                                },
                                onMoveToPodcasts = {
                                    uiState.moveTargetTracks = listOf(track)
                                },
                                onRemoveFromPodcasts = {
                                    uiState.moveTargetTracks = listOf(track)
                                },
                                onHideTrack = {
                                    onHideTrack(track)
                                    Toast.makeText(context, "Hidden from SUBCOLAB audio library", Toast.LENGTH_SHORT).show()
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
                                onEditMetadata = { uiState.metadataDialogTrack = track },
                                onOpenInFfmpegEditor = { onOpenInFfmpegEditor(track) },
                                onDelete = { uiState.deleteTargetTrack = track },
                            )
                        }
                        item { Spacer(modifier = Modifier.height(76.dp)) }
                    }
                }
            }
        }

        if (uiState.isSelectMode && uiState.selectedTrackIds.isNotEmpty()) {
            Surface(
                color = SubcolabColors.SurfaceDark,
                tonalElevation = 6.dp,
                border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${uiState.selectedTrackIds.size} track${if (uiState.selectedTrackIds.size == 1) "" else "s"} selected",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = SubcolabColors.TextPrimary,
                        )
                        Text(
                            text = if (uiState.selectedTrackIds.size == 1) "Opens in Cut mode" else "Opens in Merge mode in selected order",
                            fontSize = 11.sp,
                            color = SubcolabColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val ordered = uiState.selectedTrackIds.mapNotNull { id -> tracksById[id] }
                            if (ordered.isNotEmpty()) {
                                uiState.moveTargetTracks = ordered
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "Move to…",
                            color = SubcolabColors.GpuCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            val ordered = uiState.selectedTrackIds.mapNotNull { id -> tracksById[id] }
                            if (ordered.isNotEmpty()) {
                                uiState.isSelectMode = false
                                uiState.selectedTrackIds = emptyList()
                                onOpenMultipleInFfmpegEditor(ordered)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SagePrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCut,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "FFmpeg",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (manageDialogsInternally) {
        AudioTabDialogs(
            uiState = uiState,
            audioTracks = audioTracks,
            playlists = playlists,
            trackLyricsStates = trackLyricsStates,
            onNavigateToMode = onNavigateToMode,
            onCreatePlaylist = onCreatePlaylist,
            onRenamePlaylist = onRenamePlaylist,
            onAddTrackToPlaylist = onAddTrackToPlaylist,
            onAddTracksToPlaylist = onAddTracksToPlaylist,
            onEditTrackMetadata = onEditTrackMetadata,
            onDeleteTrack = onDeleteTrack,
            onResolveLyricsQuery = onResolveLyricsQuery,
            onLoadTrackLyricsState = onLoadTrackLyricsState,
            onSearchLyricsOnline = onSearchLyricsOnline,
            onSetActiveLyricsVariant = onSetActiveLyricsVariant,
            onGenerateWhisperLyrics = onGenerateWhisperLyrics,
            onStopWhisperLyrics = onStopWhisperLyrics,
            onDeleteTrackLyrics = onDeleteTrackLyrics,
            onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
        )
    }
}

@Composable
fun AudioTabDialogs(
    uiState: AudioTabUiState,
    audioTracks: List<AudioTrackItem>,
    playlists: List<AudioPlaylist>,
    trackLyricsStates: Map<String, TrackLyricsState>,
    onNavigateToMode: (AudioBrowseMode) -> Unit,
    onCreatePlaylist: (String, List<String>) -> AudioPlaylist?,
    onRenamePlaylist: (String, String) -> Boolean,
    onAddTrackToPlaylist: (String, String) -> Unit,
    onAddTracksToPlaylist: (String, List<String>) -> Unit = { _, _ -> },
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
    transcriptFontFamily: TranscriptFontFamily = TranscriptFontFamily.SANS,
    transcriptTextSizeSp: Int = TranscriptHelpers.DEFAULT_TEXT_SIZE_SP,
    onSetTranscriptFontFamily: (TranscriptFontFamily) -> Unit = {},
    onSetTranscriptTextSizeSp: (Int) -> Unit = {},
    onExportTranscriptTxt: (fileName: String, content: String) -> Unit = { _, _ -> },
    podcastFolders: List<PodcastFolder> = emptyList(),
    videoFolders: List<PodcastFolder> = emptyList(),
    onMoveTrackToDestination: (AudioTrackItem, MoveDestinationTab, String?) -> Unit = { _, _, _ -> },
    onCreatePodcastFolder: (name: String, initialItemKeys: List<String>, parentFolderId: String?) -> PodcastFolder? = { _, _, _ -> null },
) {
    val context = LocalContext.current
    val musicTracks = remember(audioTracks) { audioTracks.filter { !it.isPodcast } }

    LaunchedEffect(playlists, uiState.selectedPlaylistId) {
        if (uiState.selectedPlaylistId != null && playlists.none { it.id == uiState.selectedPlaylistId }) {
            uiState.selectedPlaylistId = null
        }
    }


    // Create Playlist Dialog
    if (uiState.showCreatePlaylistDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { uiState.showCreatePlaylistDialog = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = name.trim().isNotBlank(),
                    onClick = {
                        val created = onCreatePlaylist(name.trim(), emptyList())
                        if (created != null) {
                            uiState.selectedPlaylistId = created.id
                            onNavigateToMode(AudioBrowseMode.PLAYLISTS)
                        }
                        uiState.showCreatePlaylistDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.SagePrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { uiState.showCreatePlaylistDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Rename Playlist Dialog
    uiState.renameTargetPlaylist?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { uiState.renameTargetPlaylist = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Rename Playlist") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = newName.trim().isNotBlank(),
                    onClick = {
                        onRenamePlaylist(target.id, newName.trim())
                        uiState.renameTargetPlaylist = null
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { uiState.renameTargetPlaylist = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Add Track to Playlist Picker Dialog
    uiState.addTrackToPlaylistTarget?.let { targetTrack ->
        var quickName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { uiState.addTrackToPlaylistTarget = null },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text("Add to Playlist", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = targetTrack.title,
                        fontSize = 12.sp,
                        color = SubcolabColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (playlists.isEmpty()) {
                        Text(
                            text = "No playlists yet. Create one below:",
                            fontSize = 12.sp,
                            color = SubcolabColors.GpuCyan,
                        )
                    } else {
                        playlists.forEach { pl ->
                            val alreadyIn = targetTrack.id in pl.trackIds
                            Surface(
                                onClick = {
                                    onAddTrackToPlaylist(pl.id, targetTrack.id)
                                    Toast.makeText(context, "Added to ${pl.name}", Toast.LENGTH_SHORT).show()
                                    uiState.addTrackToPlaylistTarget = null
                                },
                                color = SubcolabColors.SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(pl.name, color = SubcolabColors.TextPrimary, fontSize = 13.sp)
                                    Text(
                                        text = if (alreadyIn) "Added" else "${pl.trackIds.size} songs",
                                        color = if (alreadyIn) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.5f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = quickName,
                            onValueChange = { quickName = it },
                            placeholder = { Text("New playlist name", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = quickName.trim().isNotBlank(),
                            onClick = {
                                val created = onCreatePlaylist(quickName.trim(), listOf(targetTrack.id))
                                if (created != null) {
                                    Toast.makeText(context, "Added to ${created.name}", Toast.LENGTH_SHORT).show()
                                    uiState.addTrackToPlaylistTarget = null
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text("Create")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { uiState.addTrackToPlaylistTarget = null }) {
                    Text("Close")
                }
            },
        )
    }

    // Multi-Select Add Songs to Playlist Dialog
    uiState.addSongsTargetPlaylist?.let { targetPlaylist ->
        val livePlaylist = playlists.firstOrNull { it.id == targetPlaylist.id } ?: targetPlaylist
        AddSongsToPlaylistDialog(
            playlist = livePlaylist,
            allMusicTracks = musicTracks,
            onDismiss = { uiState.addSongsTargetPlaylist = null },
            onConfirmSelected = { selectedIds ->
                if (selectedIds.isNotEmpty()) {
                    onAddTracksToPlaylist(livePlaylist.id, selectedIds)
                    Toast.makeText(
                        context,
                        "Added ${selectedIds.size} song${if (selectedIds.size == 1) "" else "s"} to ${livePlaylist.name}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                uiState.addSongsTargetPlaylist = null
            },
        )
    }

    // Full Audio Metadata Editor Dialog (Title, Artist/Singer, Album, Year + optional file rename)
    uiState.metadataDialogTrack?.let { targetTrack ->
        EditAudioMetadataDialog(
            track = targetTrack,
            onDismiss = { uiState.metadataDialogTrack = null },
            onConfirmSave = { title, artist, album, year, renameFile ->
                val ok = onEditTrackMetadata(targetTrack, title, artist, album, year, renameFile)
                if (ok) {
                    Toast.makeText(context, "Updated metadata for \"$title\"", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Title cannot be blank", Toast.LENGTH_SHORT).show()
                }
                if (ok) uiState.metadataDialogTrack = null
            },
        )
    }

    if (uiState.moveTargetTracks.isNotEmpty()) {
        val targets = uiState.moveTargetTracks
        MoveToDialog(
            title = "Move to…",
            subtitle = if (targets.size == 1) targets.first().title else "${targets.size} selected tracks",
            itemKind = MoveItemKind.AUDIO,
            initialTab = MoveDestinationTab.AUDIO,
            initialFolderId = null,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            accentColor = SubcolabColors.GpuCyan,
            onDismiss = { uiState.moveTargetTracks = emptyList() },
            onCreateFolder = { tab, name, parentId ->
                if (tab == MoveDestinationTab.PODCASTS) onCreatePodcastFolder(name, emptyList(), parentId)
                else null
            },
            onConfirm = { targetTab, targetFolderId ->
                targets.forEach { t -> onMoveTrackToDestination(t, targetTab, targetFolderId) }
                uiState.moveTargetTracks = emptyList()
                uiState.clearSelection()
                val label = when (targetTab) {
                    MoveDestinationTab.AUDIO -> "Music"
                    MoveDestinationTab.AUDIOBOOKS -> "Audiobooks"
                    MoveDestinationTab.PODCASTS -> targetFolderId?.let { id -> podcastFolders.firstOrNull { it.id == id }?.name }?.let { "Podcasts / $it" } ?: "Podcasts"
                    MoveDestinationTab.VIDEOS -> "Videos"
                }
                Toast.makeText(
                    context,
                    if (targets.size == 1) "Moved to $label" else "Moved ${targets.size} tracks to $label",
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }

    // Two-Tier Delete Confirmation Dialog for Audio & Podcasts (app-only vs device storage)
    uiState.deleteTargetTrack?.let { targetTrack ->
        DeleteAudioTrackDialog(
            track = targetTrack,
            onDismiss = { uiState.deleteTargetTrack = null },
            onConfirmDelete = { alsoDeleteFromStorage ->
                uiState.deleteTargetTrack = null
                onDeleteTrack(targetTrack, alsoDeleteFromStorage)
            },
        )
    }

    // Standalone Lyrics Viewer Dialog when inspecting lyrics for ANY track
    uiState.lyricsDialogTrack?.let { target ->
        val lyricsState = trackLyricsStates[target.id] ?: TrackLyricsState(trackId = target.id)
        TrackLyricsDialog(
            track = target,
            lyricsState = lyricsState,
            onDismiss = { uiState.lyricsDialogTrack = null },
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

@Composable
private fun EmptyAudioPlaceholder(
    title: String,
    subtitle: String,
    showActionButtons: Boolean,
    onOpenSettingsForFolders: () -> Unit,
    onRescanAudio: () -> Unit,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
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
                color = SubcolabColors.SurfaceElevated,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = SubcolabColors.SagePrimary,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = SubcolabColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (showActionButtons) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenSettingsForFolders) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Folders in Settings", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onRescanAudio) {
                        Text("Rescan", fontSize = 12.sp)
                    }
                }
            }
            if (!extraActionLabel.isNullOrBlank() && onExtraAction != null) {
                Button(
                    onClick = onExtraAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.SagePrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(extraActionLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun AudioGroupBucketRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onOpen: () -> Unit,
    onPlayAll: () -> Unit,
) {
    Surface(
        onClick = onOpen,
        color = SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = SubcolabColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onPlayAll, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play all in $title",
                    tint = SubcolabColors.SagePrimary,
                )
            }
        }
    }
}

@Composable
private fun CompactAudioTrackRow(
    track: AudioTrackItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isInsidePlaylist: Boolean,
    isDownloadJobRunning: Boolean,
    activeRunningPackId: String? = null,
    accentColor: Color = SubcolabColors.SagePrimary,
    isSelectMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onRemoveFromRecent: (() -> Unit)? = null,
    onViewLyrics: () -> Unit,
    onMoveToPodcasts: () -> Unit,
    onRemoveFromPodcasts: () -> Unit,
    onHideTrack: () -> Unit,
    onDownloadVideo: () -> Unit,
    onCopyLink: () -> Unit,
    onEditMetadata: () -> Unit,
    onOpenInFfmpegEditor: () -> Unit = {},
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val artBitmap = rememberCachedImageBitmap(track.coverArtPath, maxSizePx = 140)

    val hasPodcastProgress = track.isPodcast && track.resumePositionMs > 0L && track.durationMs > 0L
    val podcastFraction = if (hasPodcastProgress) {
        (track.resumePositionMs.toFloat() / track.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        onClick = onClick,
        color = when {
            isSelectMode && isSelected -> SubcolabColors.SagePrimary.copy(alpha = 0.22f)
            isCurrent -> accentColor.copy(alpha = 0.14f)
            else -> SubcolabColors.SurfaceDark
        },
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            if (isSelectMode && isSelected) 1.5.dp else 1.dp,
            when {
                isSelectMode && isSelected -> SubcolabColors.SagePrimary
                isCurrent -> accentColor.copy(alpha = 0.7f)
                else -> SubcolabColors.BorderSubtle.copy(alpha = 0.7f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, top = 7.dp, bottom = 7.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isSelectMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                        contentDescription = if (isSelected) "Selected" else "Not selected",
                        tint = if (isSelected) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                // Square 46dp Cover Art
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SubcolabColors.SurfaceElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    if (artBitmap != null) {
                        Image(
                            bitmap = artBitmap!!,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val rowOrigin = AudiobookEngineHelpers.resolveMediaOrigin(track)
                        val rowIcon = when (rowOrigin) {
                            AudioMediaOrigin.AUDIOBOOK -> Icons.AutoMirrored.Rounded.MenuBook
                            AudioMediaOrigin.PODCAST -> Icons.Default.Podcasts
                            AudioMediaOrigin.MUSIC -> Icons.Default.MusicNote
                        }
                        val rowTint = if (isCurrent) {
                            when (rowOrigin) {
                                AudioMediaOrigin.AUDIOBOOK -> SubcolabColors.AccentAudiobooks
                                AudioMediaOrigin.PODCAST -> SubcolabColors.AccentPodcasts
                                AudioMediaOrigin.MUSIC -> SubcolabColors.SagePrimary
                            }
                        } else {
                            SubcolabColors.TextSecondary
                        }
                        Icon(
                            imageVector = rowIcon,
                            contentDescription = null,
                            tint = rowTint,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x66000000)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // Title + Artist / Quality / Duration / Podcast Time Left
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = track.title,
                        color = if (isCurrent) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaParts = buildList {
                        track.artist?.takeIf { it.isNotBlank() }?.let { add(it) }
                        if (!track.isFromSubcolab && !track.folderLabel.isNullOrBlank()) add(track.folderLabel)
                        add(track.qualityLabel ?: track.ext.uppercase())
                        track.year?.takeIf { it.isNotBlank() }?.let { add(it) }
                        if (track.durationMs > 0L) add(formatDurationMs(track.durationMs))
                        if (hasPodcastProgress) {
                            val remMs = (track.durationMs - track.resumePositionMs).coerceAtLeast(0L)
                            val remMins = kotlin.math.ceil(remMs / 60_000.0).toInt().coerceAtLeast(1)
                            add("${remMins}m left")
                        }
                        if (track.hasLyrics) add("Lyrics")
                    }
                    Text(
                        text = metaParts.joinToString(" • "),
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 3-Dot Overflow Action Menu
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Track options",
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
                        if (!track.isPodcast) {
                            DropdownMenuItem(
                                text = { Text("Add to Playlist") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onAddToPlaylist()
                                },
                            )
                        }
                        if (isInsidePlaylist) {
                            DropdownMenuItem(
                                text = { Text("Remove from Playlist") },
                                leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onRemoveFromPlaylist()
                                },
                            )
                        }
                        if (onRemoveFromRecent != null) {
                            DropdownMenuItem(
                                text = { Text("Remove from Recent") },
                                leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onRemoveFromRecent()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("View Lyrics") },
                            leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onViewLyrics()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Move to…") },
                            leadingIcon = { Icon(Icons.Default.Podcasts, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                if (track.isPodcast) onRemoveFromPodcasts() else onMoveToPodcasts()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Don't show this audio here") },
                            leadingIcon = { Icon(Icons.Default.VisibilityOff, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onHideTrack()
                            },
                        )
                        if (track.packId != null) {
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
                        DropdownMenuItem(
                            text = { Text("Open in FFmpeg Editor") },
                            leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenInFfmpegEditor()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Edit Metadata") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            enabled = canModifyTrack,
                            onClick = {
                                menuExpanded = false
                                onEditMetadata()
                            },
                        )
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
            if (hasPodcastProgress) {
                LinearProgressIndicator(
                    progress = { podcastFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = SubcolabColors.GpuCyan,
                    trackColor = SubcolabColors.BorderSubtle.copy(alpha = 0.35f),
                )
            }
        }
    }
}

@Composable
fun MusicMiniPlayerBar(
    musicState: MusicPlaybackState,
    livePositionMsFlow: StateFlow<Long>? = null,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onVerticalDragDeltaPx: (Float) -> Unit = {},
    onVerticalDragEnd: () -> Unit = {},
) {
    val track = musicState.currentTrack ?: return
    val latestOnDragDelta by rememberUpdatedState(onVerticalDragDeltaPx)
    val latestOnDragEnd by rememberUpdatedState(onVerticalDragEnd)
    val artBitmap = rememberCachedImageBitmap(track.coverArtPath, maxSizePx = 128)
    val dur = musicState.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)

    Surface(
        color = SubcolabColors.SurfaceElevated,
        tonalElevation = 6.dp,
        border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .pointerInput(track.id) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        latestOnDragDelta(dragAmount)
                    },
                    onDragEnd = { latestOnDragEnd() },
                    onDragCancel = { latestOnDragEnd() },
                )
            }
            .clickable { onOpenNowPlaying() },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 5.dp, bottom = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(SubcolabColors.BorderSubtle.copy(alpha = 0.85f)),
                )
            }
            val miniOrigin = AudiobookEngineHelpers.resolveMediaOrigin(track)
            val miniAccent = when (miniOrigin) {
                AudioMediaOrigin.AUDIOBOOK -> SubcolabColors.AccentAudiobooks
                AudioMediaOrigin.PODCAST -> SubcolabColors.AccentPodcasts
                AudioMediaOrigin.MUSIC -> SubcolabColors.SagePrimary
            }
            MiniPlayerProgressBar(
                livePositionMsFlow = livePositionMsFlow,
                fallbackPositionMs = musicState.positionMs,
                durationMs = dur,
                accentColor = miniAccent,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SubcolabColors.SurfaceDark),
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
                            imageVector = when (miniOrigin) {
                                AudioMediaOrigin.AUDIOBOOK -> Icons.AutoMirrored.Rounded.MenuBook
                                AudioMediaOrigin.PODCAST -> Icons.Default.Podcasts
                                AudioMediaOrigin.MUSIC -> Icons.Default.MusicNote
                            },
                            contentDescription = null,
                            tint = miniAccent,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = SubcolabColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    MiniPlayerTimeSubtitle(
                        artistLabel = track.artist?.takeIf { it.isNotBlank() } ?: when (miniOrigin) {
                            AudioMediaOrigin.AUDIOBOOK -> "Audiobook"
                            AudioMediaOrigin.PODCAST -> "Podcast"
                            AudioMediaOrigin.MUSIC -> "Playing"
                        },
                        livePositionMsFlow = livePositionMsFlow,
                        fallbackPositionMs = musicState.positionMs,
                        durationMs = dur,
                    )
                }
                IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (musicState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play or Pause",
                        tint = SubcolabColors.TextPrimary,
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next Track",
                        tint = SubcolabColors.TextPrimary,
                    )
                }
                IconButton(onClick = onStop, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Stop Music",
                        tint = SubcolabColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    livePositionMsFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    durationMs: Long,
    accentColor: Color = SubcolabColors.SagePrimary,
) {
    val posMs = livePositionMsFlow?.collectAsState()?.value ?: fallbackPositionMs
    val fraction = if (durationMs > 0L) (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp),
        color = accentColor,
        trackColor = SubcolabColors.BorderSubtle.copy(alpha = 0.4f),
    )
}

@Composable
private fun MiniPlayerTimeSubtitle(
    artistLabel: String,
    livePositionMsFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    durationMs: Long,
) {
    val posMs = livePositionMsFlow?.collectAsState()?.value ?: fallbackPositionMs
    Text(
        text = "$artistLabel • ${formatDurationMs(posMs)} / ${formatDurationMs(durationMs)}",
        color = SubcolabColors.TextSecondary,
        fontSize = 11.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheetDialog(
    musicState: MusicPlaybackState,
    livePositionMsFlow: StateFlow<Long>? = null,
    trackLyricsStates: Map<String, TrackLyricsState>,
    initialTab: Int,
    sheetRevealFraction: Float = 1f,
    onDragSheetDeltaPx: (Float) -> Unit = {},
    onDragSheetEnd: () -> Unit = {},
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit = { delta ->
        onSeekTo(
            MusicPlaybackController.computeSeekTargetMs(
                musicState.positionMs,
                musicState.durationMs,
                delta,
            ),
        )
    },
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onStop: () -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery,
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit,
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit,
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit,
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit,
    onGeneratePodcastTurboTranscript: (AudioTrackItem) -> Unit = onGenerateWhisperLyrics,
    onStopWhisperLyrics: (String) -> Unit = {},
    onDeleteTrackLyrics: (AudioTrackItem) -> Unit = {},
    onAddTranslationAndTranslitToLyrics: (AudioTrackItem) -> Unit = {},
    transcriptFontFamily: TranscriptFontFamily = TranscriptFontFamily.SANS,
    transcriptTextSizeSp: Int = TranscriptHelpers.DEFAULT_TEXT_SIZE_SP,
    onSetTranscriptFontFamily: (TranscriptFontFamily) -> Unit = {},
    onSetTranscriptTextSizeSp: (Int) -> Unit = {},
    onExportTranscriptTxt: (fileName: String, content: String) -> Unit = { _, _ -> },
    audiobooks: List<com.subcolab.android.model.AudiobookEntry> = emptyList(),
    audiobookSyncJobState: com.subcolab.android.model.AudiobookSyncJobState = com.subcolab.android.model.AudiobookSyncJobState(),
    onAttachAudiobookEbook: (bookId: String, uriString: String, format: com.subcolab.android.model.EbookFormat, displayName: String) -> Unit = { _, _, _, _ -> },
    onRemoveAudiobookEbook: (bookId: String) -> Unit = {},
    onUpdateAudiobookEntry: (bookId: String, (com.subcolab.android.model.AudiobookEntry) -> com.subcolab.android.model.AudiobookEntry) -> Unit = { _, _ -> },
    onStartAudiobookSync: (bookId: String, rangeStartMs: Long, rangeDurationMs: Long) -> Unit = { _, _, _ -> },
    onCancelAudiobookSync: () -> Unit = {},
    globalKeepScreenAwake: Boolean = false,
) {
    val track = musicState.currentTrack
    if (track == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val mediaOrigin = AudiobookEngineHelpers.resolveMediaOrigin(track)
    val isAudiobookTrack = mediaOrigin == AudioMediaOrigin.AUDIOBOOK
    val isPodcastTrack = mediaOrigin == AudioMediaOrigin.PODCAST || isAudiobookTrack
    val originAccent = when (mediaOrigin) {
        AudioMediaOrigin.AUDIOBOOK -> SubcolabColors.AccentAudiobooks
        AudioMediaOrigin.PODCAST -> SubcolabColors.AccentPodcasts
        AudioMediaOrigin.MUSIC -> SubcolabColors.SagePrimary
    }

    val coroutineScope = rememberCoroutineScope()
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

    LaunchedEffect(activeTab, sheetRevealFraction > 0.05f) {
        SubcolabApp.setLyricsUiActive(activeTab == 1 && sheetRevealFraction > 0.05f)
    }
    DisposableEffect(Unit) {
        onDispose { SubcolabApp.setLyricsUiActive(false) }
    }

    val latestOnDragSheetDelta by rememberUpdatedState(onDragSheetDeltaPx)
    val latestOnDragSheetEnd by rememberUpdatedState(onDragSheetEnd)
    val latestSheetReveal by rememberUpdatedState(sheetRevealFraction)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    val queue = musicState.queue
    val curIdx = musicState.currentIndex
    val prevIdx = if (queue.size > 1 && curIdx in queue.indices) {
        (curIdx - 1 + queue.size) % queue.size
    } else -1
    val nextIdx = if (queue.size > 1 && curIdx in queue.indices && !musicState.isShuffle) {
        (curIdx + 1) % queue.size
    } else -1
    val prevTrack = queue.getOrNull(prevIdx)
    val nextTrack = queue.getOrNull(nextIdx)

    val artBitmap = rememberCachedImageBitmap(track.coverArtPath, maxSizePx = 512)
    val prevArtBitmap = rememberCachedImageBitmap(prevTrack?.coverArtPath, maxSizePx = 420)
    val nextArtBitmap = rememberCachedImageBitmap(nextTrack?.coverArtPath, maxSizePx = 420)

    Surface(
        color = SubcolabColors.Obsidian,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            // Draggable Handle + Segmented View Switcher (Player | Lyrics | Up Next)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(activeTab) {
                        var tab2HandlePull = 0f
                        detectVerticalDragGestures(
                            onDragStart = { tab2HandlePull = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                if (activeTab == 2) {
                                    tab2HandlePull = (tab2HandlePull + dragAmount).coerceAtLeast(0f)
                                } else {
                                    latestOnDragSheetDelta(dragAmount)
                                }
                            },
                            onDragEnd = {
                                if (activeTab == 2) {
                                    if (tab2HandlePull > 65f) {
                                        activeTab = 0
                                    }
                                    tab2HandlePull = 0f
                                } else {
                                    latestOnDragSheetEnd()
                                }
                            },
                            onDragCancel = {
                                if (activeTab == 2) {
                                    tab2HandlePull = 0f
                                } else {
                                    latestOnDragSheetEnd()
                                }
                            },
                        )
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(SubcolabColors.BorderSubtle),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "Player",
                            when {
                                isAudiobookTrack -> "eBook"
                                isPodcastTrack -> "Transcript"
                                else -> "Lyrics"
                            },
                            "Up Next (${musicState.queue.size})",
                        ).forEachIndexed { idx, label ->
                            FilterChip(
                                selected = activeTab == idx,
                                onClick = { activeTab = idx },
                                label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = originAccent,
                                    selectedLabelColor = if (isAudiobookTrack) SubcolabColors.Obsidian else Color.White,
                                    containerColor = SubcolabColors.SurfaceElevated,
                                    labelColor = SubcolabColors.TextPrimary,
                                ),
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            tint = SubcolabColors.TextSecondary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            AnimatedContent(
                targetState = activeTab,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                transitionSpec = {
                    when {
                        initialState == 0 && targetState == 2 -> {
                            (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(220)))
                                .togetherWith(slideOutVertically(tween(200)) { -it / 4 } + fadeOut(tween(180)))
                        }
                        initialState == 2 && targetState == 0 -> {
                            (slideInVertically(tween(240)) { -it / 2 } + fadeIn(tween(220)))
                                .togetherWith(slideOutVertically(tween(200)) { it / 4 } + fadeOut(tween(180)))
                        }
                        targetState > initialState -> {
                            (slideInHorizontally(tween(230)) { it / 2 } + fadeIn(tween(210)))
                                .togetherWith(slideOutHorizontally(tween(190)) { -it / 3 } + fadeOut(tween(170)))
                        }
                        else -> {
                            (slideInHorizontally(tween(230)) { -it / 2 } + fadeIn(tween(210)))
                                .togetherWith(slideOutHorizontally(tween(190)) { it / 3 } + fadeOut(tween(170)))
                        }
                    }
                },
                label = "now_playing_tab_transition",
            ) { currentTab ->
                when (currentTab) {
                    // Tab 0: Full Music Player Controls with Interactive Drag Animations
                    0 -> {
                        val latestOnNext by rememberUpdatedState(onNext)
                        val latestOnPrev by rememberUpdatedState(onPrevious)
                        val latestOnJump by rememberUpdatedState(onJumpToQueueIndex)
                        val queuePullPx = remember { Animatable(0f) }

                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        translationY = queuePullPx.value * 0.35f
                                        val pullFraction = (-queuePullPx.value / 280f).coerceIn(0f, 1f)
                                        alpha = 1f - pullFraction * 0.45f
                                    }
                                    .pointerInput(track.id) {
                                        detectVerticalDragGestures(
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                if (latestSheetReveal < 0.995f || (dragAmount > 0f && queuePullPx.value >= -1f)) {
                                                    latestOnDragSheetDelta(dragAmount)
                                                } else {
                                                    coroutineScope.launch {
                                                        queuePullPx.snapTo((queuePullPx.value + dragAmount).coerceIn(-360f, 0f))
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                if (latestSheetReveal < 0.995f) {
                                                    latestOnDragSheetEnd()
                                                }
                                                coroutineScope.launch {
                                                    if (queuePullPx.value < -95f) {
                                                        queuePullPx.snapTo(0f)
                                                        activeTab = 2
                                                    } else {
                                                        queuePullPx.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 420f))
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                if (latestSheetReveal < 0.995f) {
                                                    latestOnDragSheetEnd()
                                                }
                                                coroutineScope.launch {
                                                    queuePullPx.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 420f))
                                                }
                                            },
                                        )
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                // Sideways-Draggable Song Carousel (Shows Previous / Current / Next Song Live!)
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f, fill = false)
                                        .clipToBounds(),
                                ) {
                                    val cardWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                                    val trackDragX = remember(track.id) { Animatable(0f) }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pointerInput(track.id, prevIdx, nextIdx, musicState.isShuffle) {
                                                detectHorizontalDragGestures(
                                                    onHorizontalDrag = { change, dragAmount ->
                                                        change.consume()
                                                        coroutineScope.launch {
                                                            trackDragX.snapTo(
                                                                (trackDragX.value + dragAmount).coerceIn(-cardWidthPx, cardWidthPx),
                                                            )
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        coroutineScope.launch {
                                                            val dx = trackDragX.value
                                                            val threshold = cardWidthPx * 0.22f
                                                            when {
                                                                dx < -threshold && queue.isNotEmpty() -> {
                                                                    trackDragX.animateTo(-cardWidthPx, tween(160))
                                                                    if (nextIdx >= 0 && !musicState.isShuffle) {
                                                                        latestOnJump(nextIdx)
                                                                    } else {
                                                                        latestOnNext()
                                                                    }
                                                                    trackDragX.snapTo(0f)
                                                                }
                                                                dx > threshold && queue.isNotEmpty() -> {
                                                                    trackDragX.animateTo(cardWidthPx, tween(160))
                                                                    if (prevIdx >= 0) {
                                                                        latestOnJump(prevIdx)
                                                                    } else {
                                                                        latestOnPrev()
                                                                    }
                                                                    trackDragX.snapTo(0f)
                                                                }
                                                                else -> {
                                                                    trackDragX.animateTo(
                                                                        0f,
                                                                        spring(dampingRatio = 0.82f, stiffness = 440f),
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    },
                                                    onDragCancel = {
                                                        coroutineScope.launch {
                                                            trackDragX.animateTo(
                                                                0f,
                                                                spring(dampingRatio = 0.82f, stiffness = 440f),
                                                            )
                                                        }
                                                    },
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val prevHintTrack = prevTrack ?: if (queue.size > 1) track else null
                                        val nextHintTrack = nextTrack ?: if (queue.size > 1) track else null

                                        if (trackDragX.value > 2f && prevHintTrack != null) {
                                            val p = (trackDragX.value / cardWidthPx).coerceIn(0f, 1f)
                                            PlayerTrackHeroCard(
                                                track = prevHintTrack,
                                                artBitmap = if (prevHintTrack.id == prevTrack?.id) prevArtBitmap else null,
                                                swipeLabel = "Previous Track",
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .graphicsLayer {
                                                        translationX = trackDragX.value - cardWidthPx
                                                        alpha = 0.35f + 0.65f * p
                                                        val s = 0.90f + 0.10f * p
                                                        scaleX = s
                                                        scaleY = s
                                                    },
                                            )
                                        }

                                        PlayerTrackHeroCard(
                                            track = track,
                                            artBitmap = artBitmap,
                                            swipeLabel = null,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .graphicsLayer {
                                                    val p = (kotlin.math.abs(trackDragX.value) / cardWidthPx).coerceIn(0f, 1f)
                                                    translationX = trackDragX.value
                                                    alpha = 1f - 0.35f * p
                                                    val s = 1f - 0.08f * p
                                                    scaleX = s
                                                    scaleY = s
                                                },
                                        )

                                        if (trackDragX.value < -2f && nextHintTrack != null) {
                                            val p = (-trackDragX.value / cardWidthPx).coerceIn(0f, 1f)
                                            PlayerTrackHeroCard(
                                                track = nextHintTrack,
                                                artBitmap = if (nextHintTrack.id == nextTrack?.id) nextArtBitmap else null,
                                                swipeLabel = if (musicState.isShuffle) "Next Shuffle" else "Next Track",
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .graphicsLayer {
                                                        translationX = trackDragX.value + cardWidthPx
                                                        alpha = 0.35f + 0.65f * p
                                                        val s = 0.90f + 0.10f * p
                                                        scaleX = s
                                                        scaleY = s
                                                    },
                                            )
                                        }
                                    }
                                }

                                // Scrubbable Progress Slider (isolated leaf composable so artwork & transport buttons don't recompose on ticks)
                                NowPlayingProgressSection(
                                    trackId = track.id,
                                    durationMs = musicState.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L),
                                    livePositionMsFlow = livePositionMsFlow,
                                    fallbackPositionMs = musicState.positionMs,
                                    accentColor = originAccent,
                                    onSeekTo = onSeekTo,
                                )

                                // Main Transport Buttons:
                                // For Podcasts & Audiobooks: [ |◄ ] ( ►/❚❚ ) [ ►| ] + dedicated LongFormSkipRow below (no duplicate ±10s).
                                // For Music: keep existing [Previous] [-10s] [Play/Pause] [+10s] [Next] row untouched.
                                if (isPodcastTrack) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                                            Icon(
                                                imageVector = Icons.Default.SkipPrevious,
                                                contentDescription = "Previous",
                                                tint = SubcolabColors.TextPrimary,
                                                modifier = Modifier.size(34.dp),
                                            )
                                        }
                                        Surface(
                                            onClick = onTogglePlayPause,
                                            shape = CircleShape,
                                            color = originAccent,
                                            modifier = Modifier.size(64.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = if (musicState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                    contentDescription = "Play or Pause",
                                                    tint = if (isAudiobookTrack) SubcolabColors.Obsidian else Color.White,
                                                    modifier = Modifier.size(34.dp),
                                                )
                                            }
                                        }
                                        IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                                            Icon(
                                                imageVector = Icons.Default.SkipNext,
                                                contentDescription = "Next",
                                                tint = SubcolabColors.TextPrimary,
                                                modifier = Modifier.size(34.dp),
                                            )
                                        }
                                    }
                                    com.subcolab.android.ui.components.LongFormSkipRow(
                                        accentColor = originAccent,
                                        onSeekBy = onSeekBy,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(onClick = onPrevious, modifier = Modifier.size(46.dp)) {
                                            Icon(
                                                imageVector = Icons.Default.SkipPrevious,
                                                contentDescription = "Previous",
                                                tint = SubcolabColors.TextPrimary,
                                                modifier = Modifier.size(32.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onSeekBy(-MusicPlaybackController.SKIP_STEP_MS) },
                                            modifier = Modifier.size(46.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Replay10,
                                                contentDescription = "Skip back 10 seconds",
                                                tint = SubcolabColors.TextPrimary,
                                                modifier = Modifier.size(30.dp),
                                            )
                                        }
                                        Surface(
                                            onClick = onTogglePlayPause,
                                            shape = CircleShape,
                                            color = originAccent,
                                            modifier = Modifier.size(64.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = if (musicState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                    contentDescription = "Play or Pause",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(34.dp),
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onSeekBy(MusicPlaybackController.SKIP_STEP_MS) },
                                            modifier = Modifier.size(46.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Forward10,
                                                contentDescription = "Skip forward 10 seconds",
                                                tint = SubcolabColors.TextPrimary,
                                                modifier = Modifier.size(30.dp),
                                            )
                                        }
                                        IconButton(onClick = onNext, modifier = Modifier.size(46.dp)) {
                                            Icon(
                                                imageVector = Icons.Default.SkipNext,
                                                contentDescription = "Next",
                                                tint = SubcolabColors.TextPrimary,
                                                modifier = Modifier.size(32.dp),
                                            )
                                        }
                                    }
                                }

                                // Compact secondary row for Shuffle & Repeat
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = onToggleShuffle,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Shuffle,
                                            contentDescription = "Shuffle",
                                            tint = if (musicState.isShuffle) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (musicState.isShuffle) "Shuffle On" else "Shuffle",
                                            fontSize = 11.5.sp,
                                            color = if (musicState.isShuffle) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    TextButton(
                                        onClick = onCycleRepeat,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (musicState.repeatMode == RepeatMode.ONE) {
                                                Icons.Default.RepeatOne
                                            } else {
                                                Icons.Default.Repeat
                                            },
                                            contentDescription = "Repeat Mode",
                                            tint = if (musicState.repeatMode != RepeatMode.OFF) {
                                                SubcolabColors.GpuCyan
                                            } else {
                                                SubcolabColors.TextSecondary
                                            },
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = when (musicState.repeatMode) {
                                                RepeatMode.OFF -> "Repeat Off"
                                                RepeatMode.ALL -> "Repeat All"
                                                RepeatMode.ONE -> "Repeat One"
                                            },
                                            fontSize = 11.5.sp,
                                            color = if (musicState.repeatMode != RepeatMode.OFF) {
                                                SubcolabColors.GpuCyan
                                            } else {
                                                SubcolabColors.TextSecondary
                                            },
                                        )
                                    }
                                }

                                // Utility Row: Lyrics Button, Speed Button, Up Next Queue, Stop
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val transcriptAccent = if (isPodcastTrack) originAccent else SubcolabColors.GpuCyan
                                    OutlinedButton(
                                        onClick = { activeTab = 1 },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (musicState.lyrics.isNotEmpty()) transcriptAccent.copy(alpha = 0.7f)
                                            else SubcolabColors.BorderSubtle,
                                        ),
                                    ) {
                                        Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp), tint = transcriptAccent)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = when {
                                                isAudiobookTrack -> "eBook"
                                                isPodcastTrack -> "Transcript"
                                                else -> "Lyrics"
                                            },
                                            fontSize = 11.5.sp,
                                            color = transcriptAccent,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }

                                    DirectSpeedPickerPill(
                                        playbackSpeed = musicState.playbackSpeed,
                                        accentColor = SubcolabColors.GpuCyan,
                                        onSelectSpeed = onSetSpeed,
                                        horizontalPadding = 10.dp,
                                        verticalPadding = 9.dp,
                                    )

                                    OutlinedButton(
                                        onClick = { activeTab = 2 },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Queue", fontSize = 12.sp)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            onStop()
                                            latestOnDismiss()
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.6f)),
                                    ) {
                                        Icon(Icons.Default.Stop, contentDescription = "Stop", tint = SubcolabColors.DangerRed, modifier = Modifier.size(16.dp))
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp, bottom = 2.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowUp,
                                        contentDescription = null,
                                        tint = SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (nextTrack != null) "Swipe up for Up Next: ${nextTrack.title}" else "Swipe up for Up Next Queue",
                                        fontSize = 11.sp,
                                        color = SubcolabColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // Live Rising Preview Drawer When Pulling UP Toward Up Next Queue
                            if (queuePullPx.value < -6f) {
                                val pullProgress = (-queuePullPx.value / 150f).coerceIn(0f, 1f)
                                Surface(
                                    color = SubcolabColors.SurfaceDark,
                                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                                    border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            translationY = (1f - pullProgress) * (containerHeightPx * 0.35f)
                                            alpha = pullProgress
                                        },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = if (queuePullPx.value < -95f) "Release to open Up Next (${queue.size})" else "Up Next (${queue.size})",
                                            color = SubcolabColors.GpuCyan,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        val previewStart = (curIdx + 1).coerceAtLeast(0)
                                        val upcoming = if (previewStart < queue.size) {
                                            queue.subList(previewStart, minOf(previewStart + 3, queue.size))
                                        } else queue.take(3)
                                        upcoming.forEach { upTrack ->
                                            Text(
                                                text = "• ${upTrack.title}",
                                                color = SubcolabColors.TextPrimary,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Tab 1: eBook Reader for Audiobooks, Transcript Reader for Podcasts, Lyrics for Music
                    1 -> {
                        val activeBookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(track)
                        val matchingAudiobook = if (isAudiobookTrack && activeBookId != null) {
                            audiobooks.firstOrNull { it.id == activeBookId }
                        } else null
                        if (matchingAudiobook != null) {
                            AudiobookEbookView(
                                book = matchingAudiobook,
                                isPlaying = musicState.isPlaying,
                                livePositionMsFlow = livePositionMsFlow,
                                fallbackPositionMs = musicState.positionMs,
                                accentColor = originAccent,
                                syncJobState = audiobookSyncJobState,
                                onTogglePlayPause = onTogglePlayPause,
                                onSeekTo = onSeekTo,
                                onSeekBy = onSeekBy,
                                onAttachEbook = { uri, fmt, name -> onAttachAudiobookEbook(matchingAudiobook.id, uri, fmt, name) },
                                onRemoveEbook = { onRemoveAudiobookEbook(matchingAudiobook.id) },
                                onUpdateBook = { transform -> onUpdateAudiobookEntry(matchingAudiobook.id, transform) },
                                onStartColabSync = { onStartAudiobookSync(matchingAudiobook.id, 0L, 0L) },
                                onStartQuickColabSync = { startMs, durMs -> onStartAudiobookSync(matchingAudiobook.id, startMs, durMs) },
                                onCancelColabSync = onCancelAudiobookSync,
                                globalKeepScreenAwake = globalKeepScreenAwake,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            val state = trackLyricsStates[track.id] ?: TrackLyricsState(trackId = track.id)
                            LyricsPanelContent(
                                track = track,
                                fallbackLines = musicState.lyrics,
                                lyricsState = state,
                                currentPositionMs = musicState.positionMs,
                                durationMs = musicState.durationMs.coerceAtLeast(track.durationMs),
                                isPlaying = musicState.isPlaying,
                                playbackSpeed = musicState.playbackSpeed,
                                livePositionMsFlow = livePositionMsFlow,
                                isCurrentPlayingTrack = true,
                                transcriptFontFamily = transcriptFontFamily,
                                transcriptTextSizeSp = transcriptTextSizeSp,
                                onSetTranscriptFontFamily = onSetTranscriptFontFamily,
                                onSetTranscriptTextSizeSp = onSetTranscriptTextSizeSp,
                                onExportTranscriptTxt = onExportTranscriptTxt,
                                onResolveLyricsQuery = onResolveLyricsQuery,
                                onLoadTrackLyricsState = onLoadTrackLyricsState,
                                onSearchLyricsOnline = onSearchLyricsOnline,
                                onSetActiveLyricsVariant = onSetActiveLyricsVariant,
                                onGenerateWhisperLyrics = onGenerateWhisperLyrics,
                                onGeneratePodcastTurboTranscript = onGeneratePodcastTurboTranscript,
                                onStopWhisperLyrics = onStopWhisperLyrics,
                                onDeleteTrackLyrics = onDeleteTrackLyrics,
                                onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
                                onSeekTo = onSeekTo,
                                onSeekBy = onSeekBy,
                                onTogglePlayPause = onTogglePlayPause,
                                onSetSpeed = onSetSpeed,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    // Tab 2: Rock-Solid Drag-and-Drop Queue (Outer LazyColumn Gesture + Swipe-to-Remove)
                    else -> {
                        val queueListState = rememberLazyListState()
                        val latestOnMove by rememberUpdatedState(onMoveQueueItem)
                        var draggedIndex by remember { mutableStateOf<Int?>(null) }
                        var dragOffsetY by remember { mutableFloatStateOf(0f) }
                        var tab2OverscrollPull by remember { mutableFloatStateOf(0f) }

                        val tab2NestedScroll = remember(queueListState) {
                            object : NestedScrollConnection {
                                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                                    if (available.y < 0f && tab2OverscrollPull > 0f) {
                                        tab2OverscrollPull = (tab2OverscrollPull + available.y).coerceAtLeast(0f)
                                    }
                                    return Offset.Zero
                                }

                                override fun onPostScroll(
                                    consumed: Offset,
                                    available: Offset,
                                    source: NestedScrollSource,
                                ): Offset {
                                    val atTop = queueListState.firstVisibleItemIndex == 0 &&
                                        queueListState.firstVisibleItemScrollOffset == 0
                                    if (draggedIndex == null && atTop && available.y > 0f) {
                                        tab2OverscrollPull += available.y
                                        if (tab2OverscrollPull > 95f) {
                                            tab2OverscrollPull = 0f
                                            activeTab = 0
                                        }
                                        return Offset(0f, available.y)
                                    }
                                    if (consumed.y != 0f || available.y < 0f) {
                                        tab2OverscrollPull = 0f
                                    }
                                    return Offset.Zero
                                }

                                override suspend fun onPreFling(available: Velocity): Velocity {
                                    val atTop = queueListState.firstVisibleItemIndex == 0 &&
                                        queueListState.firstVisibleItemScrollOffset == 0
                                    if (draggedIndex == null && (tab2OverscrollPull > 45f || (atTop && available.y > 800f))) {
                                        tab2OverscrollPull = 0f
                                        activeTab = 0
                                        return available
                                    }
                                    tab2OverscrollPull = 0f
                                    return Velocity.Zero
                                }
                            }
                        }

                        val seenCounts = HashMap<String, Int>()
                        val keyedQueue = musicState.queue.map { item ->
                            val occ = (seenCounts[item.id] ?: 0) + 1
                            seenCounts[item.id] = occ
                            "${item.id}#$occ" to item
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(tab2NestedScroll),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) {
                                        var pullDown = 0f
                                        detectVerticalDragGestures(
                                            onDragStart = { pullDown = 0f },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                pullDown += dragAmount
                                            },
                                            onDragEnd = {
                                                if (pullDown > 70f) activeTab = 0
                                            },
                                        )
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Up Next (${musicState.queue.size}) • Hold & drag to reorder • Swipe to remove",
                                    fontSize = 11.sp,
                                    color = SubcolabColors.TextSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onToggleShuffle) {
                                    Icon(
                                        Icons.Default.Shuffle,
                                        contentDescription = null,
                                        tint = if (musicState.isShuffle) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (musicState.isShuffle) "Shuffle On" else "Shuffle",
                                        fontSize = 12.sp,
                                        color = if (musicState.isShuffle) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                    )
                                }
                            }

                            LazyColumn(
                                state = queueListState,
                                modifier = Modifier
                                    .weight(1f)
                                    .pointerInput(queueListState) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { offset ->
                                                val hitItem = queueListState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                                                    offset.y >= item.offset && offset.y <= item.offset + item.size
                                                }
                                                draggedIndex = hitItem?.index
                                                dragOffsetY = 0f
                                            },
                                            onDragEnd = {
                                                draggedIndex = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggedIndex = null
                                                dragOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                val curIdx = draggedIndex ?: return@detectDragGesturesAfterLongPress
                                                dragOffsetY += dragAmount.y

                                                val visible = queueListState.layoutInfo.visibleItemsInfo
                                                val curInfo = visible.firstOrNull { it.index == curIdx }
                                                    ?: return@detectDragGesturesAfterLongPress
                                                val curCenterY = curInfo.offset + curInfo.size / 2f + dragOffsetY

                                                val nextInfo = visible.firstOrNull { it.index == curIdx + 1 }
                                                if (nextInfo != null && curCenterY > nextInfo.offset + nextInfo.size / 2f) {
                                                    latestOnMove(curIdx, curIdx + 1)
                                                    draggedIndex = curIdx + 1
                                                    dragOffsetY -= (nextInfo.offset - curInfo.offset).toFloat()
                                                } else {
                                                    val prevInfo = visible.firstOrNull { it.index == curIdx - 1 }
                                                    if (prevInfo != null && curCenterY < prevInfo.offset + prevInfo.size / 2f) {
                                                        latestOnMove(curIdx, curIdx - 1)
                                                        draggedIndex = curIdx - 1
                                                        dragOffsetY += (curInfo.offset - prevInfo.offset).toFloat()
                                                    }
                                                }

                                                val viewportEnd = queueListState.layoutInfo.viewportEndOffset
                                                val viewportStart = queueListState.layoutInfo.viewportStartOffset
                                                when {
                                                    curCenterY > viewportEnd - 72f -> {
                                                        coroutineScope.launch { queueListState.scrollBy(16f) }
                                                    }
                                                    curCenterY < viewportStart + 72f -> {
                                                        coroutineScope.launch { queueListState.scrollBy(-16f) }
                                                    }
                                                }
                                            },
                                        )
                                    },
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                itemsIndexed(
                                    items = keyedQueue,
                                    key = { _, pair -> pair.first },
                                ) { idx, (stableKey, qTrack) ->
                                    val isCurrent = idx == musicState.currentIndex
                                    val isBeingDragged = draggedIndex == idx
                                    val dismissState = rememberSwipeToDismissBoxState(
                                        confirmValueChange = { value ->
                                            if (draggedIndex == null &&
                                                (value == SwipeToDismissBoxValue.StartToEnd ||
                                                    value == SwipeToDismissBoxValue.EndToStart)
                                            ) {
                                                val liveIdx = keyedQueue.indexOfFirst { it.first == stableKey }
                                                if (liveIdx >= 0) onRemoveQueueItem(liveIdx)
                                                true
                                            } else false
                                        },
                                    )

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .zIndex(if (isBeingDragged) 2f else 0f)
                                            .graphicsLayer {
                                                translationY = if (isBeingDragged) dragOffsetY else 0f
                                                scaleX = if (isBeingDragged) 1.02f else 1f
                                                scaleY = if (isBeingDragged) 1.02f else 1f
                                            },
                                    ) {
                                        SwipeToDismissBox(
                                            state = dismissState,
                                            enableDismissFromStartToEnd = draggedIndex == null,
                                            enableDismissFromEndToStart = draggedIndex == null,
                                            backgroundContent = {
                                                if (draggedIndex == null &&
                                                    dismissState.dismissDirection != SwipeToDismissBoxValue.Settled
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(SubcolabColors.DangerRed.copy(alpha = 0.22f))
                                                            .padding(horizontal = 16.dp),
                                                        contentAlignment = Alignment.CenterEnd,
                                                    ) {
                                                        Text(
                                                            text = "Remove",
                                                            color = SubcolabColors.DangerRed,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                        )
                                                    }
                                                }
                                            },
                                        ) {
                                            Surface(
                                                onClick = { onJumpToQueueIndex(idx) },
                                                color = when {
                                                    isBeingDragged -> SubcolabColors.SurfaceElevated
                                                    isCurrent -> Color(0xFF1F2F28)
                                                    else -> SubcolabColors.SurfaceDark
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    when {
                                                        isBeingDragged -> SubcolabColors.GpuCyan
                                                        isCurrent -> SubcolabColors.SagePrimary.copy(alpha = 0.75f)
                                                        else -> SubcolabColors.BorderSubtle.copy(alpha = 0.6f)
                                                    },
                                                ),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.DragHandle,
                                                        contentDescription = "Hold & drag to reorder",
                                                        tint = if (isBeingDragged) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                    Text(
                                                        text = "${idx + 1}",
                                                        fontSize = 11.sp,
                                                        color = if (isCurrent) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(20.dp),
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = qTrack.title,
                                                            color = if (isCurrent) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                            fontSize = 13.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        val subtitleText = buildList {
                                                            if (qTrack.isVideo) add("Video")
                                                            qTrack.artist?.takeIf { it.isNotBlank() }?.let { add(it) }
                                                                ?: (qTrack.qualityLabel ?: qTrack.ext.uppercase()).let { add(it) }
                                                        }.joinToString(" • ")
                                                        Text(
                                                            text = subtitleText,
                                                            color = SubcolabColors.TextSecondary,
                                                            fontSize = 11.sp,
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
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerTrackHeroCard(
    track: AudioTrackItem,
    artBitmap: ImageBitmap?,
    swipeLabel: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!swipeLabel.isNullOrBlank()) {
            Text(
                text = swipeLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.GpuCyan,
            )
        }
        val heroOrigin = AudiobookEngineHelpers.resolveMediaOrigin(track)
        val heroAccent = when (heroOrigin) {
            AudioMediaOrigin.AUDIOBOOK -> SubcolabColors.AccentAudiobooks
            AudioMediaOrigin.PODCAST -> SubcolabColors.AccentPodcasts
            AudioMediaOrigin.MUSIC -> SubcolabColors.SagePrimary
        }
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.5.dp, heroAccent.copy(alpha = 0.5f)),
            modifier = Modifier.size(210.dp),
        ) {
            if (artBitmap != null) {
                Image(
                    bitmap = artBitmap,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = when (heroOrigin) {
                            AudioMediaOrigin.AUDIOBOOK -> Icons.AutoMirrored.Rounded.MenuBook
                            AudioMediaOrigin.PODCAST -> Icons.Default.Podcasts
                            AudioMediaOrigin.MUSIC -> Icons.Default.MusicNote
                        },
                        contentDescription = null,
                        tint = heroAccent,
                        modifier = Modifier.size(72.dp),
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        ) {
            Text(
                text = track.title,
                color = SubcolabColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildList {
                    track.artist?.takeIf { it.isNotBlank() }?.let { add(it) }
                    track.album?.takeIf { it.isNotBlank() }?.let { add(it) }
                    track.year?.takeIf { it.isNotBlank() }?.let { add(it) }
                    add(track.qualityLabel ?: track.ext.uppercase())
                }.joinToString(" • "),
                color = SubcolabColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

@Composable
private fun NowPlayingProgressSection(
    trackId: String,
    durationMs: Long,
    livePositionMsFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    accentColor: Color = SubcolabColors.SagePrimary,
    onSeekTo: (Long) -> Unit,
) {
    var isScrubbing by remember(trackId) { mutableStateOf(false) }
    var scrubMs by remember(trackId) { mutableFloatStateOf(0f) }
    val livePosMs = livePositionMsFlow?.collectAsState()?.value ?: fallbackPositionMs
    val durMs = durationMs.coerceAtLeast(1L)
    val displayPos = if (isScrubbing) scrubMs else livePosMs.coerceIn(0L, durMs).toFloat()

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = displayPos.coerceIn(0f, durMs.toFloat()),
            onValueChange = {
                isScrubbing = true
                scrubMs = it
            },
            onValueChangeFinished = {
                isScrubbing = false
                onSeekTo(scrubMs.toLong())
            },
            valueRange = 0f..durMs.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = SubcolabColors.SurfaceElevated,
            ),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatDurationMs(displayPos.toLong()), fontSize = 12.sp, color = SubcolabColors.TextSecondary)
            Text(formatDurationMs(durMs), fontSize = 12.sp, color = SubcolabColors.TextSecondary)
        }
    }
}

private val TranscriptSansFontFamily = FontFamily(
    Font(resId = R.font.transcript_sans, weight = FontWeight.Normal, style = FontStyle.Normal),
)
private val TranscriptSerifFontFamily = FontFamily(
    Font(resId = R.font.transcript_serif, weight = FontWeight.Normal, style = FontStyle.Normal),
)
private val TranscriptMonoFontFamily = FontFamily(
    Font(resId = R.font.transcript_mono, weight = FontWeight.Normal, style = FontStyle.Normal),
)

private fun resolveComposeFontFamily(fontFamily: TranscriptFontFamily): FontFamily = when (fontFamily) {
    TranscriptFontFamily.SANS -> TranscriptSansFontFamily
    TranscriptFontFamily.SERIF -> TranscriptSerifFontFamily
    TranscriptFontFamily.MONO -> TranscriptMonoFontFamily
    TranscriptFontFamily.SYSTEM -> FontFamily.Default
}

@Composable
private fun TranscriptDisplayOptionsButton(
    fontFamily: TranscriptFontFamily,
    textSizeSp: Int,
    onSelectFontFamily: (TranscriptFontFamily) -> Unit,
    onChangeTextSizeSp: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val clampedSize = TranscriptHelpers.clampTextSizeSp(textSizeSp)
    val accent = SubcolabColors.AccentPodcasts

    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(34.dp),
        ) {
            Text(
                text = "Aa",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = resolveComposeFontFamily(fontFamily),
                fontStyle = FontStyle.Normal,
                color = if (expanded) accent else SubcolabColors.TextPrimary,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = SubcolabColors.SurfaceDark,
        ) {
            Column(
                modifier = Modifier
                    .width(236.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Reading Font",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SubcolabColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TranscriptFontFamily.entries.forEach { option ->
                        val selected = option == fontFamily
                        Surface(
                            onClick = { onSelectFontFamily(option) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) accent.copy(alpha = 0.2f) else SubcolabColors.SurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (selected) accent else SubcolabColors.BorderSubtle,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = option.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = resolveComposeFontFamily(option),
                                    fontStyle = FontStyle.Normal,
                                    color = if (selected) accent else SubcolabColors.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Text Size",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SubcolabColors.TextSecondary,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            onClick = {
                                if (clampedSize > TranscriptHelpers.MIN_TEXT_SIZE_SP) {
                                    onChangeTextSizeSp(clampedSize - 1)
                                }
                            },
                            enabled = clampedSize > TranscriptHelpers.MIN_TEXT_SIZE_SP,
                            shape = RoundedCornerShape(8.dp),
                            color = SubcolabColors.SurfaceElevated,
                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                        ) {
                            Text(
                                text = "A\u2212",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (clampedSize > TranscriptHelpers.MIN_TEXT_SIZE_SP) {
                                    SubcolabColors.TextPrimary
                                } else {
                                    SubcolabColors.TextSecondary.copy(alpha = 0.4f)
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Text(
                            text = "${clampedSize}sp",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SubcolabColors.TextPrimary,
                        )
                        Surface(
                            onClick = {
                                if (clampedSize < TranscriptHelpers.MAX_TEXT_SIZE_SP) {
                                    onChangeTextSizeSp(clampedSize + 1)
                                }
                            },
                            enabled = clampedSize < TranscriptHelpers.MAX_TEXT_SIZE_SP,
                            shape = RoundedCornerShape(8.dp),
                            color = SubcolabColors.SurfaceElevated,
                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                        ) {
                            Text(
                                text = "A+",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (clampedSize < TranscriptHelpers.MAX_TEXT_SIZE_SP) {
                                    SubcolabColors.TextPrimary
                                } else {
                                    SubcolabColors.TextSecondary.copy(alpha = 0.4f)
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptPlaybackDock(
    trackId: String,
    durationMs: Long,
    fallbackPositionMs: Long,
    livePositionMsFlow: StateFlow<Long>?,
    isPlaying: Boolean,
    playbackSpeed: Float,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onJumpToSeekTarget: (Long) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    accentColor: Color = SubcolabColors.AccentPodcasts,
    modifier: Modifier = Modifier,
) {
    var isScrubbing by remember(trackId) { mutableStateOf(false) }
    var scrubMs by remember(trackId) { mutableFloatStateOf(0f) }
    var speedMenuExpanded by remember { mutableStateOf(false) }

    val livePosMs = livePositionMsFlow?.collectAsState()?.value ?: fallbackPositionMs
    val durMs = durationMs.coerceAtLeast(1L)
    val displayPos = if (isScrubbing) scrubMs else livePosMs.coerceIn(0L, durMs).toFloat()
    val accent = accentColor

    Surface(
        color = SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.7f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Slider(
                value = displayPos.coerceIn(0f, durMs.toFloat()),
                onValueChange = {
                    isScrubbing = true
                    scrubMs = it
                },
                onValueChangeFinished = {
                    val target = scrubMs.toLong().coerceIn(0L, durMs)
                    isScrubbing = false
                    onJumpToSeekTarget(target)
                    onSeekTo(target)
                },
                valueRange = 0f..durMs.toFloat(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = SubcolabColors.SurfaceElevated,
                ),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDurationMs(displayPos.toLong()),
                    fontSize = 10.5.sp,
                    color = SubcolabColors.TextSecondary,
                )
                Text(
                    text = formatDurationMs(durMs),
                    fontSize = 10.5.sp,
                    color = SubcolabColors.TextSecondary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        val target = MusicPlaybackController.computeSeekTargetMs(
                            currentPositionMs = livePosMs,
                            durationMs = durMs,
                            deltaMs = -MusicPlaybackController.SKIP_STEP_MS,
                        )
                        onJumpToSeekTarget(target)
                        onSeekBy(-MusicPlaybackController.SKIP_STEP_MS)
                    },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = "Skip back 10 seconds",
                        tint = SubcolabColors.TextPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = accent,
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play or Pause",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                IconButton(
                    onClick = {
                        val target = MusicPlaybackController.computeSeekTargetMs(
                            currentPositionMs = livePosMs,
                            durationMs = durMs,
                            deltaMs = MusicPlaybackController.SKIP_STEP_MS,
                        )
                        onJumpToSeekTarget(target)
                        onSeekBy(MusicPlaybackController.SKIP_STEP_MS)
                    },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = "Skip forward 10 seconds",
                        tint = SubcolabColors.TextPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Box {
                    val speedActive = kotlin.math.abs(playbackSpeed - 1.0f) > 0.01f
                    Surface(
                        onClick = { speedMenuExpanded = true },
                        shape = RoundedCornerShape(10.dp),
                        color = if (speedActive) accent.copy(alpha = 0.18f) else SubcolabColors.SurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (speedActive) accent.copy(alpha = 0.65f) else SubcolabColors.BorderSubtle,
                        ),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = PlaybackSpeedOptions.format(playbackSpeed),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (speedActive) accent else SubcolabColors.TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = speedMenuExpanded,
                        onDismissRequest = { speedMenuExpanded = false },
                        containerColor = SubcolabColors.SurfaceDark,
                    ) {
                        PlaybackSpeedOptions.ALL.forEach { spd ->
                            val isSelected = kotlin.math.abs(spd - playbackSpeed) < 0.01f
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = PlaybackSpeedOptions.format(spd),
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) accent else SubcolabColors.TextPrimary,
                                        fontSize = 13.sp,
                                    )
                                },
                                onClick = {
                                    speedMenuExpanded = false
                                    onSetSpeed(spd)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsPanelContent(
    track: AudioTrackItem,
    fallbackLines: List<LyricsLine>,
    lyricsState: TrackLyricsState,
    currentPositionMs: Long,
    durationMs: Long = track.durationMs,
    isPlaying: Boolean = false,
    playbackSpeed: Float = 1.0f,
    livePositionMsFlow: StateFlow<Long>? = null,
    isCurrentPlayingTrack: Boolean,
    transcriptFontFamily: TranscriptFontFamily = TranscriptFontFamily.SANS,
    transcriptTextSizeSp: Int = TranscriptHelpers.DEFAULT_TEXT_SIZE_SP,
    onSetTranscriptFontFamily: (TranscriptFontFamily) -> Unit = {},
    onSetTranscriptTextSizeSp: (Int) -> Unit = {},
    onExportTranscriptTxt: (fileName: String, content: String) -> Unit = { _, _ -> },
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery,
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit,
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit,
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit,
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit,
    onGeneratePodcastTurboTranscript: (AudioTrackItem) -> Unit = onGenerateWhisperLyrics,
    onStopWhisperLyrics: (String) -> Unit,
    onDeleteTrackLyrics: (AudioTrackItem) -> Unit = {},
    onAddTranslationAndTranslitToLyrics: (AudioTrackItem) -> Unit = {},
    onSeekTo: ((Long) -> Unit)?,
    onSeekBy: ((Long) -> Unit)? = null,
    onTogglePlayPause: (() -> Unit)? = null,
    onSetSpeed: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    val mediaOrigin = AudiobookEngineHelpers.resolveMediaOrigin(track)
    val isAudiobook = mediaOrigin == AudioMediaOrigin.AUDIOBOOK
    val isPodcast = mediaOrigin == AudioMediaOrigin.PODCAST || isAudiobook

    var titleQuery by remember(track.id) { mutableStateOf(LyricsResolver.cleanQueryTitle(track.title)) }
    var artistQuery by remember(track.id) { mutableStateOf(track.artist?.trim().orEmpty()) }
    var showSearchEditor by remember(track.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(track.id) {
        onLoadTrackLyricsState(track, false)
    }

    LaunchedEffect(track.id) {
        val resolved = onResolveLyricsQuery(track)
        if (resolved.title.isNotBlank()) titleQuery = resolved.title
        if (resolved.artist.isNotBlank()) artistQuery = resolved.artist
    }

    val effectiveLines = if (lyricsState.hasAnyLyrics) {
        lyricsState.currentLines
    } else {
        fallbackLines
    }

    val interleavedGroups = remember(
        lyricsState.activeVariant,
        lyricsState.variantLines,
    ) {
        if (lyricsState.activeVariant == LyricsVariant.ALL_INTERLEAVED) {
            AudioLibraryHelpers.buildInterleavedLyricsGroups(
                origLines = lyricsState.variantLines[LyricsVariant.ORIGINAL].orEmpty(),
                enLines = lyricsState.variantLines[LyricsVariant.ENGLISH_TRANSLATION].orEmpty(),
                translitLines = lyricsState.variantLines[LyricsVariant.ENGLISH_TRANSLITERATION].orEmpty(),
            )
        } else emptyList()
    }

    val readerParagraphs: List<TranscriptParagraph> = remember(effectiveLines, isPodcast) {
        if (isPodcast) TranscriptHelpers.buildReaderParagraphs(effectiveLines) else emptyList()
    }
    val readerFontFamily = resolveComposeFontFamily(transcriptFontFamily)
    val readerFontSizeSp = TranscriptHelpers.clampTextSizeSp(transcriptTextSizeSp)
    val readerLineHeightSp = (readerFontSizeSp * 1.48f).toInt().coerceAtLeast(readerFontSizeSp + 6)
    val podcastAccent = if (isAudiobook) SubcolabColors.AccentAudiobooks else SubcolabColors.AccentPodcasts
    val displaySourceLabel = remember(lyricsState.sourceLabel, isPodcast) {
        TranscriptHelpers.formatSourceLabel(lyricsState.sourceLabel, isPodcast)
    }
    var userScrolledAway by remember(track.id, lyricsState.activeVariant) { mutableStateOf(false) }
    var seekOverrideMs by remember(track.id, lyricsState.activeVariant) { mutableStateOf<Long?>(null) }
    var seekJumpNonce by remember(track.id, lyricsState.activeVariant) { mutableIntStateOf(0) }
    val triggerLiveJumpToMs: (Long) -> Unit = { targetMs ->
        userScrolledAway = false
        seekOverrideMs = targetMs.coerceAtLeast(0L)
        seekJumpNonce++
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isPodcast) {
            // Podcast Header: Full-width title (up to 2 lines) + slim metadata row below
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = track.title,
                    fontWeight = FontWeight.SemiBold,
                    color = SubcolabColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontFamily = readerFontFamily,
                    fontStyle = FontStyle.Normal,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = displaySourceLabel ?: "Transcript",
                        fontSize = 11.5.sp,
                        color = SubcolabColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (effectiveLines.isNotEmpty() || interleavedGroups.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            TranscriptDisplayOptionsButton(
                                fontFamily = transcriptFontFamily,
                                textSizeSp = readerFontSizeSp,
                                onSelectFontFamily = onSetTranscriptFontFamily,
                                onChangeTextSizeSp = onSetTranscriptTextSizeSp,
                            )
                            TextButton(
                                onClick = { showSearchEditor = !showSearchEditor },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = SubcolabColors.TextSecondary,
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = if (showSearchEditor) "Hide" else "Edit",
                                    fontSize = 11.5.sp,
                                    color = SubcolabColors.TextSecondary,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val txt = TranscriptHelpers.buildPlainTextExport(
                                        lines = effectiveLines,
                                        interleavedGroups = interleavedGroups,
                                        isPodcast = true,
                                    )
                                    if (txt.isBlank()) {
                                        Toast.makeText(context, "Transcript is empty", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val fileName = TranscriptHelpers.sanitizeTranscriptFileName(track.title)
                                        onExportTranscriptTxt(fileName, txt)
                                    }
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Save transcript as .txt",
                                    tint = SubcolabColors.TextPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Music Header (unchanged)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        fontWeight = FontWeight.Bold,
                        color = SubcolabColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 14.sp,
                    )
                    displaySourceLabel?.let { src ->
                        Text(
                            text = src,
                            fontSize = 11.sp,
                            color = SubcolabColors.GpuCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (effectiveLines.isNotEmpty() || interleavedGroups.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { showSearchEditor = !showSearchEditor },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp), tint = SubcolabColors.GpuCyan)
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (showSearchEditor) "Hide" else "Edit Lyrics",
                                fontSize = 11.sp,
                                color = SubcolabColors.GpuCyan,
                            )
                        }
                        TextButton(
                            onClick = {
                                val fullText = if (interleavedGroups.isNotEmpty()) {
                                    interleavedGroups.joinToString("\n\n") { grp ->
                                        listOfNotNull(grp.originalText, grp.englishText, grp.translitText)
                                            .joinToString("\n")
                                    }
                                } else {
                                    effectiveLines.joinToString("\n") { it.text }
                                }
                                clipboard.setText(AnnotatedString(fullText))
                                Toast.makeText(context, "Lyrics copied", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Copy", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        if (lyricsState.variantLines.size > 1) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(lyricsState.variantLines.keys.toList(), key = { it.name }) { variant ->
                    val selected = lyricsState.activeVariant == variant
                    FilterChip(
                        selected = selected,
                        onClick = { onSetActiveLyricsVariant(track.id, variant) },
                        label = {
                            Text(
                                text = variant.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (isPodcast) podcastAccent else SubcolabColors.SagePrimary,
                            selectedLabelColor = Color.White,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                }
            }
        }

        if (lyricsState.isEnrichingLyrics) {
            Surface(
                color = SubcolabColors.GpuCyanDark.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = SubcolabColors.GpuCyan,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = lyricsState.enrichStatusText ?: "Adding English translation & transliteration...",
                        color = SubcolabColors.GpuCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (showSearchEditor && (effectiveLines.isNotEmpty() || interleavedGroups.isNotEmpty()) && !lyricsState.isGeneratingWhisper) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = SubcolabColors.SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Button(
                            onClick = { onAddTranslationAndTranslitToLyrics(track) },
                            enabled = !lyricsState.isEnrichingLyrics && !lyricsState.isSearchingOnline && !lyricsState.isGeneratingWhisper,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isPodcast) podcastAccent else SubcolabColors.SagePrimary,
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Add Translation + Transliteration",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Preserves existing line timestamps untouched.",
                                color = SubcolabColors.TextSecondary,
                                fontSize = 10.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { showDeleteConfirm = true },
                                enabled = !lyricsState.isEnrichingLyrics && !lyricsState.isSearchingOnline,
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.75f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp),
                            ) {
                                Icon(
                                    Icons.Default.DeleteForever,
                                    contentDescription = null,
                                    tint = SubcolabColors.DangerRed,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isPodcast) "Delete" else "Delete Lyrics",
                                    color = SubcolabColors.DangerRed,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }

                LyricsSearchAndWhisperCard(
                    titleQuery = titleQuery,
                    artistQuery = artistQuery,
                    onTitleChange = { titleQuery = it },
                    onArtistChange = { artistQuery = it },
                    isSearchingOnline = lyricsState.isSearchingOnline,
                    notFoundOnline = lyricsState.notFoundOnline,
                    showWhisperOption = true,
                    errorMessage = lyricsState.errorMessage,
                    mediaOrigin = mediaOrigin,
                    onSearchOnline = { onSearchLyricsOnline(track, titleQuery, artistQuery) },
                    onGenerateWhisper = { onGenerateWhisperLyrics(track) },
                    onGeneratePodcastTurbo = { onGeneratePodcastTurboTranscript(track) },
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                lyricsState.isLoading && effectiveLines.isEmpty() && interleavedGroups.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                color = if (isPodcast) podcastAccent else SubcolabColors.SagePrimary,
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text = if (isPodcast) {
                                    "Checking embedded transcript & local cache..."
                                } else {
                                    "Checking embedded audio tags & local .lrc / .txt cache..."
                                },
                                fontSize = 12.sp,
                                color = SubcolabColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                lyricsState.isGeneratingWhisper -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(16.dp),
                        ) {
                            CircularProgressIndicator(color = SubcolabColors.SubtitleYellow, modifier = Modifier.size(34.dp))
                            Text(
                                text = if (isPodcast) "Generating AI Transcript" else "Generating AI Lyrics",
                                color = SubcolabColors.SubtitleYellow,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = lyricsState.whisperStatusText ?: "Transcribing Original, English & Transliteration...",
                                color = SubcolabColors.TextSecondary,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = { onStopWhisperLyrics(track.id) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.85f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = if (isPodcast) "Stop AI Transcript" else "Stop AI Lyrics",
                                    tint = SubcolabColors.DangerRed,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Stop",
                                    color = SubcolabColors.DangerRed,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }

                interleavedGroups.isNotEmpty() -> {
                    val lyricsListState = rememberLazyListState()
                    val liveLyricsPosMs = if (isCurrentPlayingTrack && livePositionMsFlow != null) {
                        livePositionMsFlow.collectAsState().value
                    } else {
                        currentPositionMs
                    }
                    val effectiveLyricsPosMs = if (isPodcast) (seekOverrideMs ?: liveLyricsPosMs) else liveLyricsPosMs
                    val activeIdx = remember(interleavedGroups, effectiveLyricsPosMs, isCurrentPlayingTrack) {
                        if (!isCurrentPlayingTrack || effectiveLyricsPosMs < 0L) -1
                        else TranscriptHelpers.findActiveGroupIndex(interleavedGroups, effectiveLyricsPosMs)
                    }

                    if (isPodcast) {
                        LaunchedEffect(lyricsListState) {
                            lyricsListState.interactionSource.interactions.collect { interaction ->
                                if (interaction is DragInteraction.Start) {
                                    userScrolledAway = true
                                    seekOverrideMs = null
                                }
                            }
                        }
                        LaunchedEffect(seekOverrideMs, liveLyricsPosMs) {
                            val target = seekOverrideMs ?: return@LaunchedEffect
                            if (kotlin.math.abs(liveLyricsPosMs - target) <= 2_500L) {
                                seekOverrideMs = null
                            } else {
                                kotlinx.coroutines.delay(1_500L)
                                if (seekOverrideMs == target) {
                                    seekOverrideMs = null
                                }
                            }
                        }
                    }
                    LaunchedEffect(activeIdx, seekJumpNonce, track.id, lyricsState.activeVariant, userScrolledAway) {
                        if (isCurrentPlayingTrack && (!isPodcast || !userScrolledAway)) {
                            val scrollTarget = when {
                                activeIdx >= 0 -> (activeIdx - 1).coerceAtLeast(0)
                                isPodcast && seekJumpNonce > 0 -> 0
                                else -> return@LaunchedEffect
                            }
                            runCatching {
                                lyricsListState.animateScrollToItem(scrollTarget)
                            }
                        }
                    }

                    LazyColumn(
                        state = lyricsListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = if (isPodcast) 56.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(if (isPodcast) 12.dp else 10.dp),
                    ) {
                        itemsIndexed(interleavedGroups) { idx, group ->
                            val canSeek = isCurrentPlayingTrack && onSeekTo != null && group.startMs >= 0L
                            val isActive = idx == activeIdx
                            if (isPodcast) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isActive) podcastAccent.copy(alpha = 0.12f) else Color.Transparent)
                                        .clickable(enabled = canSeek) {
                                            triggerLiveJumpToMs(group.startMs)
                                            onSeekTo?.invoke(group.startMs)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .fillMaxHeight()
                                                .background(if (isActive) podcastAccent else Color.Transparent),
                                        )
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            group.originalText?.let { txt ->
                                                Text(
                                                    text = TranscriptHelpers.stripCueMetadata(txt),
                                                    color = if (isActive) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.68f),
                                                    fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                                                    fontSize = readerFontSizeSp.sp,
                                                    lineHeight = readerLineHeightSp.sp,
                                                    fontFamily = readerFontFamily,
                                                    fontStyle = FontStyle.Normal,
                                                )
                                            }
                                            group.englishText?.let { txt ->
                                                Text(
                                                    text = TranscriptHelpers.stripCueMetadata(txt),
                                                    color = if (isActive) SubcolabColors.TextPrimary.copy(alpha = 0.9f) else SubcolabColors.TextSecondary.copy(alpha = 0.6f),
                                                    fontWeight = FontWeight.Normal,
                                                    fontSize = (readerFontSizeSp - 1).coerceAtLeast(13).sp,
                                                    lineHeight = (readerLineHeightSp - 2).coerceAtLeast(18).sp,
                                                    fontFamily = readerFontFamily,
                                                    fontStyle = FontStyle.Normal,
                                                )
                                            }
                                            group.translitText?.let { txt ->
                                                Text(
                                                    text = TranscriptHelpers.stripCueMetadata(txt),
                                                    color = if (isActive) SubcolabColors.TextSecondary else SubcolabColors.TextSecondary.copy(alpha = 0.5f),
                                                    fontWeight = FontWeight.Normal,
                                                    fontSize = (readerFontSizeSp - 2).coerceAtLeast(12).sp,
                                                    lineHeight = (readerLineHeightSp - 4).coerceAtLeast(16).sp,
                                                    fontFamily = readerFontFamily,
                                                    fontStyle = FontStyle.Normal,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Surface(
                                    onClick = { if (canSeek) onSeekTo?.invoke(group.startMs) },
                                    enabled = canSeek,
                                    color = if (isActive) SubcolabColors.SagePrimary.copy(alpha = 0.16f) else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        group.originalText?.let { txt ->
                                            Text(
                                                text = txt,
                                                color = if (isActive) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary.copy(alpha = 0.68f),
                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                                fontSize = if (isActive) 16.sp else 13.sp,
                                                lineHeight = if (isActive) 22.sp else 18.sp,
                                            )
                                        }
                                        group.englishText?.let { txt ->
                                            Text(
                                                text = txt,
                                                color = if (isActive) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary.copy(alpha = 0.72f),
                                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                                fontSize = if (isActive) 15.sp else 12.sp,
                                                lineHeight = if (isActive) 20.sp else 17.sp,
                                            )
                                        }
                                        group.translitText?.let { txt ->
                                            Text(
                                                text = txt,
                                                color = if (isActive) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary.copy(alpha = 0.55f),
                                                fontWeight = FontWeight.Normal,
                                                fontSize = if (isActive) 13.sp else 11.sp,
                                                lineHeight = if (isActive) 18.sp else 15.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isPodcast && userScrolledAway && isCurrentPlayingTrack && activeIdx >= 0) {
                        Surface(
                            onClick = {
                                userScrolledAway = false
                                seekOverrideMs = null
                                coroutineScope.launch {
                                    runCatching {
                                        lyricsListState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0))
                                    }
                                }
                            },
                            color = SubcolabColors.SurfaceDark,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, podcastAccent.copy(alpha = 0.65f)),
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 6.dp, bottom = 10.dp),
                        ) {
                            Text(
                                text = "Live",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SubcolabColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                isPodcast && readerParagraphs.isNotEmpty() -> {
                    // Option A: Calm Reader-Flow Podcast Transcript (zero timestamps, 3dp left accent bar)
                    val transcriptListState = rememberLazyListState()
                    val livePosMs = if (isCurrentPlayingTrack && livePositionMsFlow != null) {
                        livePositionMsFlow.collectAsState().value
                    } else {
                        currentPositionMs
                    }
                    val effectivePosMs = seekOverrideMs ?: livePosMs
                    val activeIdx = remember(readerParagraphs, effectivePosMs, isCurrentPlayingTrack) {
                        if (!isCurrentPlayingTrack) -1
                        else TranscriptHelpers.findActiveParagraphIndex(readerParagraphs, effectivePosMs)
                    }

                    LaunchedEffect(transcriptListState) {
                        transcriptListState.interactionSource.interactions.collect { interaction ->
                            if (interaction is DragInteraction.Start) {
                                userScrolledAway = true
                                seekOverrideMs = null
                            }
                        }
                    }
                    LaunchedEffect(seekOverrideMs, livePosMs) {
                        val target = seekOverrideMs ?: return@LaunchedEffect
                        if (kotlin.math.abs(livePosMs - target) <= 2_500L) {
                            seekOverrideMs = null
                        } else {
                            kotlinx.coroutines.delay(1_500L)
                            if (seekOverrideMs == target) {
                                seekOverrideMs = null
                            }
                        }
                    }
                    LaunchedEffect(activeIdx, seekJumpNonce, track.id, lyricsState.activeVariant, userScrolledAway) {
                        if (isCurrentPlayingTrack && !userScrolledAway) {
                            val scrollTarget = when {
                                activeIdx >= 0 -> (activeIdx - 1).coerceAtLeast(0)
                                seekJumpNonce > 0 -> 0
                                else -> return@LaunchedEffect
                            }
                            runCatching {
                                transcriptListState.animateScrollToItem(scrollTarget)
                            }
                        }
                    }

                    LazyColumn(
                        state = transcriptListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 56.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(readerParagraphs) { idx, para ->
                            val canSeek = isCurrentPlayingTrack && onSeekTo != null && para.startMs >= 0L
                            val isActive = idx == activeIdx
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isActive) podcastAccent.copy(alpha = 0.12f) else Color.Transparent)
                                    .clickable(enabled = canSeek) {
                                        triggerLiveJumpToMs(para.startMs)
                                        onSeekTo?.invoke(para.startMs)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .fillMaxHeight()
                                            .background(if (isActive) podcastAccent else Color.Transparent),
                                    )
                                    Text(
                                        text = para.text,
                                        color = if (isActive) {
                                            SubcolabColors.TextPrimary
                                        } else {
                                            SubcolabColors.TextSecondary.copy(alpha = 0.68f)
                                        },
                                        fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                                        fontSize = readerFontSizeSp.sp,
                                        lineHeight = readerLineHeightSp.sp,
                                        fontFamily = readerFontFamily,
                                        fontStyle = FontStyle.Normal,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (userScrolledAway && isCurrentPlayingTrack && activeIdx >= 0) {
                        Surface(
                            onClick = {
                                userScrolledAway = false
                                seekOverrideMs = null
                                coroutineScope.launch {
                                    runCatching {
                                        transcriptListState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0))
                                    }
                                }
                            },
                            color = SubcolabColors.SurfaceDark,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, podcastAccent.copy(alpha = 0.65f)),
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 6.dp, bottom = 10.dp),
                        ) {
                            Text(
                                text = "Live",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SubcolabColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                effectiveLines.isNotEmpty() -> {
                    // Music Lyrics view (unchanged)
                    val lyricsListState = rememberLazyListState()
                    val liveLyricsPosMs = if (isCurrentPlayingTrack && livePositionMsFlow != null) {
                        livePositionMsFlow.collectAsState().value
                    } else {
                        currentPositionMs
                    }
                    val activeIdx = remember(effectiveLines, liveLyricsPosMs, isCurrentPlayingTrack) {
                        if (!isCurrentPlayingTrack || liveLyricsPosMs < 0L) -1
                        else effectiveLines.indexOfLast {
                            it.startMs >= 0L && liveLyricsPosMs in it.startMs..it.endMs
                        }
                    }
                    LaunchedEffect(activeIdx, track.id, lyricsState.activeVariant) {
                        if (isCurrentPlayingTrack && activeIdx >= 0) {
                            runCatching {
                                lyricsListState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0))
                            }
                        }
                    }
                    LazyColumn(
                        state = lyricsListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(effectiveLines) { idx, line ->
                            val canSeek = isCurrentPlayingTrack && onSeekTo != null && line.startMs >= 0L
                            val isActive = idx == activeIdx
                            Surface(
                                onClick = { if (canSeek) onSeekTo?.invoke(line.startMs) },
                                enabled = canSeek,
                                color = if (isActive) SubcolabColors.SagePrimary.copy(alpha = 0.18f) else Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = line.text,
                                    color = if (isActive) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary.copy(alpha = 0.65f),
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = if (isActive) 17.sp else 14.sp,
                                    lineHeight = if (isActive) 24.sp else 20.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            color = if (lyricsState.notFoundOnline) {
                                SubcolabColors.SubtitleYellowDark
                            } else {
                                SubcolabColors.SurfaceElevated
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (lyricsState.notFoundOnline) {
                                    SubcolabColors.SubtitleYellow.copy(alpha = 0.65f)
                                } else {
                                    SubcolabColors.BorderSubtle.copy(alpha = 0.6f)
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = when {
                                        lyricsState.notFoundOnline -> "Not found online"
                                        isPodcast -> "No local or embedded transcript found"
                                        else -> "No local or embedded lyrics found"
                                    },
                                    color = if (lyricsState.notFoundOnline) {
                                        SubcolabColors.SubtitleYellow
                                    } else {
                                        SubcolabColors.TextPrimary
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                )
                                Text(
                                    text = when {
                                        lyricsState.notFoundOnline ->
                                            "Edit the title / artist below to retry online search, or generate a transcript via Gemini API / Whisper AI."
                                        isAudiobook ->
                                            "Generate a synced transcript via Gemini API / Whisper AI below."
                                        isPodcast ->
                                            "Generate a synced transcript via Gemini API / Whisper AI, or search online sources below."
                                        else ->
                                            "Search online lyrics sources (LRCLIB, Lyrics.ovh, ChartLyrics) or generate synced Original + English + Transliteration via Gemini API / Whisper AI."
                                    },
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        }

                        LyricsSearchAndWhisperCard(
                            titleQuery = titleQuery,
                            artistQuery = artistQuery,
                            onTitleChange = { titleQuery = it },
                            onArtistChange = { artistQuery = it },
                            isSearchingOnline = lyricsState.isSearchingOnline,
                            notFoundOnline = lyricsState.notFoundOnline,
                            showWhisperOption = true,
                            errorMessage = lyricsState.errorMessage,
                            mediaOrigin = mediaOrigin,
                            onSearchOnline = { onSearchLyricsOnline(track, titleQuery, artistQuery) },
                            onGenerateWhisper = { onGenerateWhisperLyrics(track) },
                            onGeneratePodcastTurbo = { onGeneratePodcastTurboTranscript(track) },
                        )
                    }
                }
            }
        }

        // Pinned compact bottom playback dock on Podcast Transcript screen
        if (isPodcast && isCurrentPlayingTrack && onSeekTo != null && onTogglePlayPause != null && onSetSpeed != null) {
            val resolvedSeekBy = onSeekBy ?: { delta ->
                onSeekTo(
                    MusicPlaybackController.computeSeekTargetMs(
                        currentPositionMs,
                        durationMs,
                        delta,
                    ),
                )
            }
            TranscriptPlaybackDock(
                trackId = track.id,
                durationMs = durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L),
                fallbackPositionMs = currentPositionMs,
                livePositionMsFlow = livePositionMsFlow,
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                onSeekTo = onSeekTo,
                onSeekBy = resolvedSeekBy,
                onJumpToSeekTarget = triggerLiveJumpToMs,
                onTogglePlayPause = onTogglePlayPause,
                onSetSpeed = onSetSpeed,
                accentColor = podcastAccent,
            )
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = SubcolabColors.SurfaceDark,
            title = { Text(if (isPodcast) "Delete Transcript?" else "Delete Lyrics?") },
            text = {
                Text(
                    text = if (isPodcast) {
                        "Remove saved transcript for \"${track.title}\"? You can regenerate it with AI anytime."
                    } else {
                        "Remove saved lyrics for \"${track.title}\"? You can search online or regenerate with AI anytime."
                    },
                    color = SubcolabColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        showSearchEditor = false
                        onDeleteTrackLyrics(track)
                        Toast.makeText(
                            context,
                            if (isPodcast) "Transcript deleted" else "Lyrics deleted",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.DangerRed,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun LyricsSearchAndWhisperCard(
    titleQuery: String,
    artistQuery: String,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    isSearchingOnline: Boolean,
    notFoundOnline: Boolean,
    showWhisperOption: Boolean,
    errorMessage: String?,
    mediaOrigin: AudioMediaOrigin = AudioMediaOrigin.MUSIC,
    onSearchOnline: () -> Unit,
    onGenerateWhisper: () -> Unit,
    onGeneratePodcastTurbo: () -> Unit = onGenerateWhisper,
) {
    val isAudiobook = mediaOrigin == AudioMediaOrigin.AUDIOBOOK
    val isPodcast = mediaOrigin == AudioMediaOrigin.PODCAST
    val fieldAccent = when (mediaOrigin) {
        AudioMediaOrigin.AUDIOBOOK -> SubcolabColors.AccentAudiobooks
        AudioMediaOrigin.PODCAST -> SubcolabColors.AccentPodcasts
        AudioMediaOrigin.MUSIC -> SubcolabColors.GpuCyan
    }
    val titleFieldLabel = when (mediaOrigin) {
        AudioMediaOrigin.AUDIOBOOK -> "Book Title"
        AudioMediaOrigin.PODCAST -> "Episode Title"
        AudioMediaOrigin.MUSIC -> "Song Title"
    }
    val artistFieldLabel = when (mediaOrigin) {
        AudioMediaOrigin.AUDIOBOOK -> "Author (Optional)"
        AudioMediaOrigin.PODCAST -> "Host / Author"
        AudioMediaOrigin.MUSIC -> "Artist (Optional)"
    }
    val aiButtonLabel = when (mediaOrigin) {
        AudioMediaOrigin.AUDIOBOOK, AudioMediaOrigin.PODCAST -> "Generate Transcript via AI"
        AudioMediaOrigin.MUSIC -> "Get Lyrics via AI (Gemini / Whisper)"
    }
    val showOnlineSearch = !isAudiobook

    Surface(
        color = SubcolabColors.SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SubcolabColors.BorderSubtle.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = titleQuery,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(titleFieldLabel, fontSize = 11.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = fieldAccent,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            OutlinedTextField(
                value = artistQuery,
                onValueChange = onArtistChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(artistFieldLabel, fontSize = 11.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = fieldAccent,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            if (showOnlineSearch) {
                Button(
                    onClick = onSearchOnline,
                    enabled = !isSearchingOnline && titleQuery.trim().isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = fieldAccent,
                        contentColor = SubcolabColors.Obsidian,
                    ),
                ) {
                    if (isSearchingOnline) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = SubcolabColors.Obsidian,
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isPodcast) "Searching Online..." else "Searching Lyrics Online...",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    } else {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                notFoundOnline -> "Search / Edit Query"
                                isPodcast -> "Search Transcript Online"
                                else -> "Search for Lyrics Online"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            if (isPodcast) {
                Button(
                    onClick = onGeneratePodcastTurbo,
                    enabled = !isSearchingOnline,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.AccentPodcasts,
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Generate Transcript (Colab Turbo)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "Compresses speech on phone first (libopus 20k / aac 24k), then runs faster-whisper large-v3-turbo on Colab T4 — zero Gemini API. Saved locally for offline reuse.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
            }

            if (showWhisperOption) {
                if (showOnlineSearch || isPodcast) {
                    HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.45f))
                }
                OutlinedButton(
                    onClick = onGenerateWhisper,
                    enabled = !isSearchingOnline,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.8f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = SubcolabColors.SubtitleYellow,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = aiButtonLabel,
                        color = SubcolabColors.SubtitleYellow,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
                Text(
                    text = if (isAudiobook || isPodcast) {
                        "Uses your Gemini API key (if configured) or Colab T4 Whisper to generate a synced transcript saved locally as UTF-8."
                    } else {
                        "Uses your Gemini API key (if configured) or Colab T4 Whisper to transcribe Original, English Translation & Transliteration, saved locally as UTF-8."
                    },
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    color = SubcolabColors.DangerRed,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun AddSongsToPlaylistDialog(
    playlist: AudioPlaylist,
    allMusicTracks: List<AudioTrackItem>,
    onDismiss: () -> Unit,
    onConfirmSelected: (List<String>) -> Unit,
) {
    var filterQuery by remember { mutableStateOf("") }
    var selectedTrackIds by remember(playlist.id) { mutableStateOf<Set<String>>(emptySet()) }
    val existingIds = remember(playlist.trackIds) { playlist.trackIds.toSet() }

    val filteredTracks = remember(allMusicTracks, filterQuery) {
        val q = filterQuery.trim()
        if (q.isBlank()) allMusicTracks
        else allMusicTracks.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.orEmpty().contains(q, ignoreCase = true)
        }
    }

    val selectableIds = remember(filteredTracks, existingIds) {
        filteredTracks.map { it.id }.filter { it !in existingIds }
    }
    val allFilteredSelected = selectableIds.isNotEmpty() && selectableIds.all { it in selectedTrackIds }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Add Songs to ${playlist.name}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${selectedTrackIds.size} selected",
                            fontSize = 12.sp,
                            color = SubcolabColors.GpuCyan,
                        )
                    }
                    if (selectableIds.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                selectedTrackIds = if (allFilteredSelected) {
                                    selectedTrackIds - selectableIds.toSet()
                                } else {
                                    selectedTrackIds + selectableIds
                                }
                            },
                        ) {
                            Text(
                                text = if (allFilteredSelected) "Clear" else "Select All",
                                fontSize = 12.sp,
                                color = SubcolabColors.GpuCyan,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search songs or artist...", fontSize = 12.sp) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filteredTracks, key = { it.id }) { track ->
                        val alreadyAdded = track.id in existingIds
                        val isChecked = alreadyAdded || track.id in selectedTrackIds
                        Surface(
                            onClick = {
                                if (!alreadyAdded) {
                                    selectedTrackIds = if (track.id in selectedTrackIds) {
                                        selectedTrackIds - track.id
                                    } else {
                                        selectedTrackIds + track.id
                                    }
                                }
                            },
                            color = when {
                                alreadyAdded -> SubcolabColors.SurfaceElevated.copy(alpha = 0.45f)
                                isChecked -> SubcolabColors.SagePrimary.copy(alpha = 0.16f)
                                else -> SubcolabColors.SurfaceElevated
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isChecked && !alreadyAdded) SubcolabColors.SagePrimary.copy(alpha = 0.7f)
                                else SubcolabColors.BorderSubtle.copy(alpha = 0.45f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    enabled = !alreadyAdded,
                                    onCheckedChange = { checked ->
                                        if (!alreadyAdded) {
                                            selectedTrackIds = if (checked) {
                                                selectedTrackIds + track.id
                                            } else {
                                                selectedTrackIds - track.id
                                            }
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = SubcolabColors.SagePrimary,
                                    ),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        color = if (alreadyAdded) SubcolabColors.TextSecondary else SubcolabColors.TextPrimary,
                                        fontWeight = if (isChecked && !alreadyAdded) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            track.artist?.takeIf { it.isNotBlank() },
                                            track.qualityLabel ?: track.ext.uppercase(),
                                        ).joinToString(" • "),
                                        color = SubcolabColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (alreadyAdded) {
                                    Text(
                                        text = "Added",
                                        color = SubcolabColors.SagePrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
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
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onConfirmSelected(selectedTrackIds.toList()) },
                        enabled = selectedTrackIds.isNotEmpty(),
                        modifier = Modifier.weight(1.4f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SagePrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(
                            text = "Add Selected (${selectedTrackIds.size})",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeleteAudioTrackDialog(
    track: AudioTrackItem,
    onDismiss: () -> Unit,
    onConfirmDelete: (alsoDeleteFromStorage: Boolean) -> Unit,
) {
    var alsoDeleteFromStorage by remember(track.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
        title = {
            Text(
                text = if (track.isPodcast) "Delete Podcast" else "Delete Audio",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Remove \"${track.title}\" from SUBCOLAB's library?",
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
                    text = if (alsoDeleteFromStorage) {
                        "Original audio file will be permanently deleted from device storage."
                    } else {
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
                onClick = { onConfirmDelete(alsoDeleteFromStorage) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SubcolabColors.DangerRed,
                    contentColor = Color.White,
                ),
            ) {
                Text("Delete", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SubcolabColors.TextSecondary)
            }
        },
    )
}

@Composable
internal fun TrackLyricsDialog(
    track: AudioTrackItem,
    lyricsState: TrackLyricsState,
    onDismiss: () -> Unit,
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery,
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit,
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit,
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit,
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit,
    onGeneratePodcastTurboTranscript: (AudioTrackItem) -> Unit = onGenerateWhisperLyrics,
    onStopWhisperLyrics: (String) -> Unit = {},
    onDeleteTrackLyrics: (AudioTrackItem) -> Unit = {},
    onAddTranslationAndTranslitToLyrics: (AudioTrackItem) -> Unit = {},
    transcriptFontFamily: TranscriptFontFamily = TranscriptFontFamily.SANS,
    transcriptTextSizeSp: Int = TranscriptHelpers.DEFAULT_TEXT_SIZE_SP,
    onSetTranscriptFontFamily: (TranscriptFontFamily) -> Unit = {},
    onSetTranscriptTextSizeSp: (Int) -> Unit = {},
    onExportTranscriptTxt: (fileName: String, content: String) -> Unit = { _, _ -> },
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (track.isPodcast) "Transcript" else "Lyrics",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (!track.isPodcast) {
                            Text(
                                text = track.title,
                                fontSize = 12.sp,
                                color = SubcolabColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider(
                    color = SubcolabColors.BorderSubtle.copy(alpha = 0.5f),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                LyricsPanelContent(
                    track = track,
                    fallbackLines = emptyList(),
                    lyricsState = lyricsState,
                    currentPositionMs = -1L,
                    isCurrentPlayingTrack = false,
                    transcriptFontFamily = transcriptFontFamily,
                    transcriptTextSizeSp = transcriptTextSizeSp,
                    onSetTranscriptFontFamily = onSetTranscriptFontFamily,
                    onSetTranscriptTextSizeSp = onSetTranscriptTextSizeSp,
                    onExportTranscriptTxt = onExportTranscriptTxt,
                    onResolveLyricsQuery = onResolveLyricsQuery,
                    onLoadTrackLyricsState = onLoadTrackLyricsState,
                    onSearchLyricsOnline = onSearchLyricsOnline,
                    onSetActiveLyricsVariant = onSetActiveLyricsVariant,
                    onGenerateWhisperLyrics = onGenerateWhisperLyrics,
                    onGeneratePodcastTurboTranscript = onGeneratePodcastTurboTranscript,
                    onStopWhisperLyrics = onStopWhisperLyrics,
                    onDeleteTrackLyrics = onDeleteTrackLyrics,
                    onAddTranslationAndTranslitToLyrics = onAddTranslationAndTranslitToLyrics,
                    onSeekTo = null,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun EditAudioMetadataDialog(
    track: AudioTrackItem,
    onDismiss: () -> Unit,
    onConfirmSave: (
        title: String,
        artist: String?,
        album: String?,
        year: String?,
        renameFile: Boolean,
    ) -> Unit,
) {
    var titleInput by remember(track.id) { mutableStateOf(track.title) }
    var artistInput by remember(track.id) { mutableStateOf(track.artist.orEmpty()) }
    var albumInput by remember(track.id) { mutableStateOf(track.album.orEmpty()) }
    var yearInput by remember(track.id) { mutableStateOf(track.year.orEmpty()) }
    var renameSavedFile by remember(track.id) { mutableStateOf(track.packId != null) }

    val titleChanged = titleInput.trim() != track.title.trim()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = SubcolabColors.GpuCyan)
                    Text(
                        text = "Edit Audio Metadata",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    text = "Update song title, artist/singer, album, or release year. Changes appear across your library, Artists tab, player, and notification.",
                    fontSize = 12.sp,
                    color = SubcolabColors.TextSecondary,
                )

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubcolabColors.GpuCyan,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                )

                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Song Title", fontSize = 12.sp) },
                    singleLine = true,
                    colors = fieldColors,
                )

                OutlinedTextField(
                    value = artistInput,
                    onValueChange = { artistInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Artist / Singer", fontSize = 12.sp) },
                    placeholder = { Text("e.g. IU, Ed Sheeran, Coldplay", fontSize = 12.sp) },
                    singleLine = true,
                    colors = fieldColors,
                )

                OutlinedTextField(
                    value = albumInput,
                    onValueChange = { albumInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Album", fontSize = 12.sp) },
                    placeholder = { Text("Optional album name", fontSize = 12.sp) },
                    singleLine = true,
                    colors = fieldColors,
                )

                OutlinedTextField(
                    value = yearInput,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() }.take(4)
                        yearInput = cleaned
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Year", fontSize = 12.sp) },
                    placeholder = { Text("e.g. 2024", fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fieldColors,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { renameSavedFile = !renameSavedFile }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = renameSavedFile,
                        onCheckedChange = { renameSavedFile = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = SubcolabColors.SagePrimary,
                        ),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Also rename saved audio file",
                            fontSize = 12.sp,
                            color = SubcolabColors.TextPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = if (titleChanged) "Updates filename when title changes" else "Only renames file if title is changed",
                            fontSize = 11.sp,
                            color = SubcolabColors.TextSecondary,
                        )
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
                        onClick = {
                            onConfirmSave(
                                titleInput.trim(),
                                artistInput.trim(),
                                albumInput.trim(),
                                yearInput.trim(),
                                renameSavedFile && titleChanged,
                            )
                        },
                        enabled = titleInput.trim().isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.GpuCyan,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                    ) {
                        Text("Save Metadata", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
