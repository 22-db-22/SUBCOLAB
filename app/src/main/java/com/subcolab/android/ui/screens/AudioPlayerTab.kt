package com.subcolab.android.ui.screens

import android.graphics.BitmapFactory
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.subcolab.android.media.ExtractedTrackQuery
import com.subcolab.android.media.LyricsResolver
import com.subcolab.android.model.AudioPlaylist
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.RepeatMode
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.ui.theme.SubcolabColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun AudioPlayerTabContent(
    audioTracks: List<AudioTrackItem>,
    playlists: List<AudioPlaylist>,
    musicState: MusicPlaybackState,
    trackLyricsStates: Map<String, TrackLyricsState>,
    isDownloadJobRunning: Boolean,
    onPlayTrack: (AudioTrackItem, List<AudioTrackItem>) -> Unit,
    onPlayAllTracks: (List<AudioTrackItem>) -> Unit,
    onPlayNext: (AudioTrackItem) -> Unit,
    onAddToQueue: (AudioTrackItem) -> Unit,
    onDownloadVideoForPack: (String?) -> String?,
    onRenamePack: (String) -> Unit,
    onDeletePack: (String) -> Unit,
    onCreatePlaylist: (String, List<String>) -> AudioPlaylist?,
    onRenamePlaylist: (String, String) -> Boolean,
    onDeletePlaylist: (String) -> Unit,
    onAddTrackToPlaylist: (String, String) -> Unit,
    onRemoveTrackFromPlaylist: (String, String) -> Unit,
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery,
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit,
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit,
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit,
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit,
    onToggleShuffleAndPlayAll: (List<AudioTrackItem>) -> Unit,
    onOpenNowPlayingSheet: (initialTab: Int) -> Unit,
    onOpenSettingsForFolders: () -> Unit,
    onRescanAudio: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var selectedPlaylistId by remember(playlists) { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renameTargetPlaylist by remember { mutableStateOf<AudioPlaylist?>(null) }
    var playlistMenuTarget by remember { mutableStateOf<AudioPlaylist?>(null) }
    var addTrackToPlaylistTarget by remember { mutableStateOf<AudioTrackItem?>(null) }
    var lyricsDialogTrack by remember { mutableStateOf<AudioTrackItem?>(null) }

    val selectedPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
    if (selectedPlaylistId != null && selectedPlaylist == null) {
        selectedPlaylistId = null
    }

    val tracksById = remember(audioTracks) { audioTracks.associateBy { it.id } }

    val playlistFilteredTracks = remember(audioTracks, selectedPlaylist, tracksById) {
        if (selectedPlaylist == null) {
            audioTracks
        } else {
            selectedPlaylist.trackIds.mapNotNull { tracksById[it] }
        }
    }

    val displayedTracks = remember(playlistFilteredTracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            playlistFilteredTracks
        } else {
            playlistFilteredTracks.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.orEmpty().contains(q, ignoreCase = true) ||
                    it.folderLabel.orEmpty().contains(q, ignoreCase = true)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact Music Toolbar (Play All | Shuffle | Playlist | Queue + Search)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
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
                    onClick = { showCreatePlaylistDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.6f)),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Playlist", color = SubcolabColors.GpuCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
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

            IconButton(
                onClick = {
                    showSearchBar = !showSearchBar
                    if (!showSearchBar) searchQuery = ""
                },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = if (showSearchBar) Icons.Default.Close else Icons.Default.Search,
                    contentDescription = "Search audio tracks",
                    tint = SubcolabColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (showSearchBar) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                placeholder = { Text("Filter songs, artist, or folder...", fontSize = 12.sp) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubcolabColors.GpuCyan,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
        }

        // Playlists Filter Bar
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = selectedPlaylist == null,
                    onClick = { selectedPlaylistId = null },
                    label = { Text("All Songs (${audioTracks.size})", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SubcolabColors.SagePrimary,
                        selectedLabelColor = Color.White,
                        containerColor = SubcolabColors.SurfaceElevated,
                        labelColor = SubcolabColors.TextPrimary,
                    ),
                )
            }

            items(playlists, key = { it.id }) { pl ->
                val isSelected = selectedPlaylist?.id == pl.id
                val validCount = pl.trackIds.count { tracksById.containsKey(it) }
                Box {
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedPlaylistId = if (isSelected) null else pl.id
                        },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text("${pl.name} ($validCount)", fontSize = 12.sp, maxLines = 1)
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Manage playlist",
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable { playlistMenuTarget = pl },
                                    )
                                }
                            }
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubcolabColors.GpuCyanDark,
                            selectedLabelColor = SubcolabColors.GpuCyan,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                    DropdownMenu(
                        expanded = playlistMenuTarget?.id == pl.id,
                        onDismissRequest = { playlistMenuTarget = null },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Play All") },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                            onClick = {
                                playlistMenuTarget = null
                                val list = pl.trackIds.mapNotNull { tracksById[it] }
                                if (list.isNotEmpty()) onPlayTrack(list.first(), list)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Rename Playlist") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                playlistMenuTarget = null
                                renameTargetPlaylist = pl
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Playlist", color = SubcolabColors.DangerRed) },
                            leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = SubcolabColors.DangerRed) },
                            onClick = {
                                playlistMenuTarget = null
                                if (selectedPlaylistId == pl.id) selectedPlaylistId = null
                                onDeletePlaylist(pl.id)
                            },
                        )
                    }
                }
            }
        }

        if (displayedTracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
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
                        text = if (selectedPlaylist != null) "No Tracks in Playlist" else "No Audio Tracks Yet",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = if (selectedPlaylist != null) {
                            "Use the 3-dot menu on any track in All Songs to add songs here."
                        } else {
                            "Share audio links -> Audio (Music), or add your device music folders in Settings."
                        },
                        fontSize = 12.sp,
                        color = SubcolabColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    if (selectedPlaylist == null) {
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
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(displayedTracks, key = { it.id }) { track ->
                    val isCurrent = musicState.currentTrack?.id == track.id
                    CompactAudioTrackRow(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && musicState.isPlaying,
                        isInsidePlaylist = selectedPlaylist != null,
                        isDownloadJobRunning = isDownloadJobRunning,
                        onClick = { onPlayTrack(track, displayedTracks) },
                        onPlayNext = {
                            onPlayNext(track)
                            Toast.makeText(context, "Playing next: ${track.title}", Toast.LENGTH_SHORT).show()
                        },
                        onAddToQueue = {
                            onAddToQueue(track)
                            Toast.makeText(context, "Added to Up Next", Toast.LENGTH_SHORT).show()
                        },
                        onAddToPlaylist = { addTrackToPlaylistTarget = track },
                        onRemoveFromPlaylist = {
                            selectedPlaylist?.let { onRemoveTrackFromPlaylist(it.id, track.id) }
                        },
                        onViewLyrics = {
                            if (isCurrent) {
                                onOpenNowPlayingSheet(1)
                            } else {
                                lyricsDialogTrack = track
                            }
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
                        onRename = { track.packId?.let { onRenamePack(it) } },
                        onDelete = { track.packId?.let { onDeletePack(it) } },
                    )
                }
                item { Spacer(modifier = Modifier.height(76.dp)) }
            }
        }
    }

    // Create Playlist Dialog
    if (showCreatePlaylistDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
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
                            selectedPlaylistId = created.id
                        }
                        showCreatePlaylistDialog = false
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
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Rename Playlist Dialog
    renameTargetPlaylist?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTargetPlaylist = null },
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
                        renameTargetPlaylist = null
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetPlaylist = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Add Track to Playlist Picker Dialog
    addTrackToPlaylistTarget?.let { targetTrack ->
        var quickName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addTrackToPlaylistTarget = null },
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
                                    addTrackToPlaylistTarget = null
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
                                    addTrackToPlaylistTarget = null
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
                TextButton(onClick = { addTrackToPlaylistTarget = null }) {
                    Text("Close")
                }
            },
        )
    }

    // Standalone Lyrics Viewer Dialog when inspecting lyrics for ANY track
    lyricsDialogTrack?.let { target ->
        val lyricsState = trackLyricsStates[target.id] ?: TrackLyricsState(trackId = target.id)
        Dialog(
            onDismissRequest = { lyricsDialogTrack = null },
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
                            Text("Lyrics", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = target.title,
                                fontSize = 12.sp,
                                color = SubcolabColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { lyricsDialogTrack = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                    HorizontalDivider(
                        color = SubcolabColors.BorderSubtle.copy(alpha = 0.5f),
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    LyricsPanelContent(
                        track = target,
                        fallbackLines = emptyList(),
                        lyricsState = lyricsState,
                        currentPositionMs = -1L,
                        isCurrentPlayingTrack = false,
                        onResolveLyricsQuery = onResolveLyricsQuery,
                        onLoadTrackLyricsState = onLoadTrackLyricsState,
                        onSearchLyricsOnline = onSearchLyricsOnline,
                        onSetActiveLyricsVariant = onSetActiveLyricsVariant,
                        onGenerateWhisperLyrics = onGenerateWhisperLyrics,
                        onSeekTo = null,
                        modifier = Modifier.weight(1f),
                    )
                }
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
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onViewLyrics: () -> Unit,
    onDownloadVideo: () -> Unit,
    onCopyLink: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val artBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = track.coverArtPath) {
        val path = track.coverArtPath
        value = if (!path.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        } else null
    }

    Surface(
        onClick = onClick,
        color = if (isCurrent) SubcolabColors.SagePrimary.copy(alpha = 0.14f) else SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (isCurrent) SubcolabColors.SagePrimary.copy(alpha = 0.7f) else SubcolabColors.BorderSubtle.copy(alpha = 0.7f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, top = 7.dp, bottom = 7.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = if (isCurrent) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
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

            // Title + Artist / Quality / Duration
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
                    if (track.durationMs > 0L) add(formatDurationMs(track.durationMs))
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
                    DropdownMenuItem(
                        text = { Text("Add to Playlist") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist()
                        },
                    )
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
                    DropdownMenuItem(
                        text = { Text("View Lyrics") },
                        leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onViewLyrics()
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
                    if (track.packId != null) {
                        DropdownMenuItem(
                            text = { Text("Rename Track") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            enabled = !isDownloadJobRunning,
                            onClick = {
                                menuExpanded = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Permanently", color = SubcolabColors.DangerRed) },
                            leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = SubcolabColors.DangerRed) },
                            enabled = !isDownloadJobRunning,
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MusicMiniPlayerBar(
    musicState: MusicPlaybackState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onOpenNowPlaying: () -> Unit,
) {
    val track = musicState.currentTrack ?: return
    val artBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = track.coverArtPath) {
        val path = track.coverArtPath
        value = if (!path.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        } else null
    }

    val dur = musicState.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    val fraction = (musicState.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

    Surface(
        color = SubcolabColors.SurfaceElevated,
        tonalElevation = 6.dp,
        border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .clickable { onOpenNowPlaying() },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = SubcolabColors.SagePrimary,
                trackColor = SubcolabColors.BorderSubtle.copy(alpha = 0.4f),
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
                            bitmap = artBitmap!!,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = SubcolabColors.SagePrimary)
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
                    Text(
                        text = (track.artist?.takeIf { it.isNotBlank() } ?: "Playing") +
                            " • ${formatDurationMs(musicState.positionMs)} / ${formatDurationMs(dur)}",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheetDialog(
    musicState: MusicPlaybackState,
    trackLyricsStates: Map<String, TrackLyricsState>,
    initialTab: Int,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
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
) {
    val track = musicState.currentTrack
    if (track == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableFloatStateOf(0f) }

    val artBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = track.coverArtPath) {
        val path = track.coverArtPath
        value = if (!path.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        } else null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SubcolabColors.Obsidian,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                // Header + Segmented View Switcher (Player | Lyrics | Up Next)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Player", "Lyrics", "Up Next (${musicState.queue.size})").forEachIndexed { idx, label ->
                            FilterChip(
                                selected = activeTab == idx,
                                onClick = { activeTab = idx },
                                label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SubcolabColors.SagePrimary,
                                    selectedLabelColor = Color.White,
                                    containerColor = SubcolabColors.SurfaceElevated,
                                    labelColor = SubcolabColors.TextPrimary,
                                ),
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Minimize player", tint = SubcolabColors.TextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                when (activeTab) {
                    // Tab 0: Full Music Player Controls
                    0 -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                color = SubcolabColors.SurfaceDark,
                                shape = RoundedCornerShape(22.dp),
                                border = BorderStroke(1.5.dp, SubcolabColors.SagePrimary.copy(alpha = 0.5f)),
                                modifier = Modifier.size(210.dp),
                            ) {
                                if (artBitmap != null) {
                                    Image(
                                        bitmap = artBitmap!!,
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = SubcolabColors.SagePrimary,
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
                                        add(track.qualityLabel ?: track.ext.uppercase())
                                    }.joinToString(" • "),
                                    color = SubcolabColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Scrubbable Progress Slider
                            val durMs = musicState.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
                            val displayPos = if (isScrubbing) scrubMs else musicState.positionMs.coerceIn(0L, durMs).toFloat()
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
                                        thumbColor = SubcolabColors.SagePrimary,
                                        activeTrackColor = SubcolabColors.SagePrimary,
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

                            // Main Transport Buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = onToggleShuffle) {
                                    Icon(
                                        imageVector = Icons.Default.Shuffle,
                                        contentDescription = "Shuffle",
                                        tint = if (musicState.isShuffle) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                                    )
                                }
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
                                    color = SubcolabColors.SagePrimary,
                                    modifier = Modifier.size(66.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (musicState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "Play or Pause",
                                            tint = Color.White,
                                            modifier = Modifier.size(36.dp),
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
                                IconButton(onClick = onCycleRepeat) {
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
                                    )
                                }
                            }

                            // Utility Row: Lyrics Button, Speed Button, Up Next Queue, Stop
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { activeTab = 1 },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (musicState.lyrics.isNotEmpty()) SubcolabColors.GpuCyan.copy(alpha = 0.7f)
                                        else SubcolabColors.BorderSubtle,
                                    ),
                                ) {
                                    Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp), tint = SubcolabColors.GpuCyan)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Lyrics", fontSize = 12.sp, color = SubcolabColors.GpuCyan)
                                }

                                val speedOptions = listOf(1.0f, 1.25f, 1.5f, 0.75f)
                                OutlinedButton(
                                    onClick = {
                                        val nextIdx = (speedOptions.indexOfFirst { kotlin.math.abs(it - musicState.playbackSpeed) < 0.05f } + 1) % speedOptions.size
                                        onSetSpeed(speedOptions[nextIdx])
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                ) {
                                    Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("${musicState.playbackSpeed}x", fontSize = 12.sp)
                                }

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
                                        onDismiss()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.6f)),
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop", tint = SubcolabColors.DangerRed, modifier = Modifier.size(16.dp))
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    // Tab 1: Embedded / Cached .txt / Key-Free Online Search / Colab Whisper AI Lyrics
                    1 -> {
                        val state = trackLyricsStates[track.id] ?: TrackLyricsState(trackId = track.id)
                        LyricsPanelContent(
                            track = track,
                            fallbackLines = musicState.lyrics,
                            lyricsState = state,
                            currentPositionMs = musicState.positionMs,
                            isCurrentPlayingTrack = true,
                            onResolveLyricsQuery = onResolveLyricsQuery,
                            onLoadTrackLyricsState = onLoadTrackLyricsState,
                            onSearchLyricsOnline = onSearchLyricsOnline,
                            onSetActiveLyricsVariant = onSetActiveLyricsVariant,
                            onGenerateWhisperLyrics = onGenerateWhisperLyrics,
                            onSeekTo = onSeekTo,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // Tab 2: Interactive Up Next Queue (Reorder + Swipe-to-Remove)
                    else -> {
                        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Up Next (${musicState.queue.size} tracks) • Swipe to remove",
                                    fontSize = 12.sp,
                                    color = SubcolabColors.TextSecondary,
                                    fontWeight = FontWeight.SemiBold,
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
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                itemsIndexed(
                                    items = musicState.queue,
                                    key = { idx, item -> "${idx}_${item.id}" },
                                ) { idx, qTrack ->
                                    val isCurrent = idx == musicState.currentIndex
                                    val dismissState = rememberSwipeToDismissBoxState(
                                        confirmValueChange = { value ->
                                            if (value == SwipeToDismissBoxValue.StartToEnd ||
                                                value == SwipeToDismissBoxValue.EndToStart
                                            ) {
                                                onRemoveQueueItem(idx)
                                                true
                                            } else false
                                        },
                                    )
                                    SwipeToDismissBox(
                                        state = dismissState,
                                        enableDismissFromStartToEnd = true,
                                        enableDismissFromEndToStart = true,
                                        backgroundContent = {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(SubcolabColors.DangerRed.copy(alpha = 0.25f))
                                                    .padding(horizontal = 16.dp),
                                                contentAlignment = Alignment.CenterEnd,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteForever,
                                                    contentDescription = "Remove from queue",
                                                    tint = SubcolabColors.DangerRed,
                                                )
                                            }
                                        },
                                    ) {
                                        Surface(
                                            onClick = { onJumpToQueueIndex(idx) },
                                            color = if (isCurrent) SubcolabColors.SagePrimary.copy(alpha = 0.2f) else SubcolabColors.SurfaceDark,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isCurrent) SubcolabColors.SagePrimary.copy(alpha = 0.7f) else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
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
                                                    fontSize = 11.sp,
                                                    color = if (isCurrent) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.width(22.dp),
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
                                                    Text(
                                                        text = qTrack.artist?.takeIf { it.isNotBlank() }
                                                            ?: qTrack.qualityLabel
                                                            ?: qTrack.ext.uppercase(),
                                                        color = SubcolabColors.TextSecondary,
                                                        fontSize = 11.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { onMoveQueueItem(idx, idx - 1) },
                                                    enabled = idx > 0,
                                                    modifier = Modifier.size(30.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.ArrowUpward,
                                                        contentDescription = "Move Up",
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { onMoveQueueItem(idx, idx + 1) },
                                                    enabled = idx < musicState.queue.lastIndex,
                                                    modifier = Modifier.size(30.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.ArrowDownward,
                                                        contentDescription = "Move Down",
                                                        modifier = Modifier.size(16.dp),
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

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

@Composable
private fun LyricsPanelContent(
    track: AudioTrackItem,
    fallbackLines: List<LyricsLine>,
    lyricsState: TrackLyricsState,
    currentPositionMs: Long,
    isCurrentPlayingTrack: Boolean,
    onResolveLyricsQuery: suspend (AudioTrackItem) -> ExtractedTrackQuery,
    onLoadTrackLyricsState: (AudioTrackItem, Boolean) -> Unit,
    onSearchLyricsOnline: (AudioTrackItem, String?, String?) -> Unit,
    onSetActiveLyricsVariant: (String, LyricsVariant) -> Unit,
    onGenerateWhisperLyrics: (AudioTrackItem) -> Unit,
    onSeekTo: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var titleQuery by remember(track.id) { mutableStateOf(LyricsResolver.cleanQueryTitle(track.title)) }
    var artistQuery by remember(track.id) { mutableStateOf(track.artist?.trim().orEmpty()) }
    var showSearchEditor by remember(track.id) { mutableStateOf(false) }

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

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
                lyricsState.sourceLabel?.let { src ->
                    Text(
                        text = src,
                        fontSize = 11.sp,
                        color = SubcolabColors.GpuCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (effectiveLines.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { showSearchEditor = !showSearchEditor },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(14.dp), tint = SubcolabColors.GpuCyan)
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(if (showSearchEditor) "Hide" else "Search", fontSize = 11.sp, color = SubcolabColors.GpuCyan)
                    }
                    TextButton(
                        onClick = {
                            val fullText = effectiveLines.joinToString("\n") { it.text }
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
                            selectedContainerColor = SubcolabColors.SagePrimary,
                            selectedLabelColor = Color.White,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                }
            }
        }

        if (showSearchEditor && effectiveLines.isNotEmpty() && !lyricsState.isGeneratingWhisper) {
            LyricsSearchAndWhisperCard(
                titleQuery = titleQuery,
                artistQuery = artistQuery,
                onTitleChange = { titleQuery = it },
                onArtistChange = { artistQuery = it },
                isSearchingOnline = lyricsState.isSearchingOnline,
                notFoundOnline = lyricsState.notFoundOnline,
                showWhisperOption = true,
                errorMessage = lyricsState.errorMessage,
                onSearchOnline = { onSearchLyricsOnline(track, titleQuery, artistQuery) },
                onGenerateWhisper = { onGenerateWhisperLyrics(track) },
            )
        }

        when {
            lyricsState.isLoading && effectiveLines.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(color = SubcolabColors.SagePrimary, modifier = Modifier.size(28.dp))
                        Text(
                            text = "Checking embedded audio tags & local .txt cache...",
                            fontSize = 12.sp,
                            color = SubcolabColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            lyricsState.isGeneratingWhisper -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(16.dp),
                    ) {
                        CircularProgressIndicator(color = SubcolabColors.SubtitleYellow, modifier = Modifier.size(34.dp))
                        Text(
                            text = "Generating Lyrics with Whisper AI (Colab T4)",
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
                    }
                }
            }

            effectiveLines.isNotEmpty() -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(effectiveLines) { line ->
                        val canSeek = isCurrentPlayingTrack && onSeekTo != null && line.startMs >= 0L
                        val isActive = canSeek && currentPositionMs in line.startMs..line.endMs
                        Surface(
                            onClick = { if (canSeek) onSeekTo?.invoke(line.startMs) },
                            enabled = canSeek,
                            color = if (isActive) SubcolabColors.SagePrimary.copy(alpha = 0.18f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = line.text,
                                color = if (isActive) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary.copy(alpha = 0.9f),
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                fontSize = if (isActive) 16.sp else 14.sp,
                                lineHeight = 22.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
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
                                text = if (lyricsState.notFoundOnline) {
                                    "Not found online"
                                } else {
                                    "No local or embedded lyrics found"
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
                                text = if (lyricsState.notFoundOnline) {
                                    "Edit the song title / artist below to retry online search, or generate Original + English + Transliteration lyrics using Whisper AI."
                                } else {
                                    "Search key-free lyrics sources (LRCLIB, Lyrics.ovh, ChartLyrics) with UTF-8 support and cache locally as a .txt file."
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
                        showWhisperOption = lyricsState.notFoundOnline,
                        errorMessage = lyricsState.errorMessage,
                        onSearchOnline = { onSearchLyricsOnline(track, titleQuery, artistQuery) },
                        onGenerateWhisper = { onGenerateWhisperLyrics(track) },
                    )
                }
            }
        }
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
    onSearchOnline: () -> Unit,
    onGenerateWhisper: () -> Unit,
) {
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
                label = { Text("Song Title", fontSize = 11.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubcolabColors.GpuCyan,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            OutlinedTextField(
                value = artistQuery,
                onValueChange = onArtistChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Artist (Optional)", fontSize = 11.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubcolabColors.GpuCyan,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            Button(
                onClick = onSearchOnline,
                enabled = !isSearchingOnline && titleQuery.trim().isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SubcolabColors.GpuCyan,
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
                    Text("Searching Lyrics Online...", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                } else {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (notFoundOnline) "Search / Edit Query" else "Search for Lyrics Online",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }

            if (showWhisperOption) {
                HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.45f))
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
                        text = "Get Lyrics from Whisper AI",
                        color = SubcolabColors.SubtitleYellow,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
                Text(
                    text = "Uses Colab T4 Whisper to transcribe Original, English Translation & Transliteration, saved locally as UTF-8 .txt.",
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
