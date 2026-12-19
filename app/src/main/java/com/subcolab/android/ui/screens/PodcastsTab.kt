package com.subcolab.android.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.subcolab.android.media.ExtractedTrackQuery
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioScanStatus
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.util.rememberCachedImageBitmap
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs

private val PODCAST_SPEED_OPTIONS = listOf(1.0f, 1.25f, 1.5f, 2.0f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastsTabContent(
    audioTracks: List<AudioTrackItem>,
    videoPodcastTracks: List<AudioTrackItem> = emptyList(),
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
    onOpenNowPlayingSheet: (initialTab: Int) -> Unit,
    onBrowseAudioTab: () -> Unit,
    onRescanAudio: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var searchQuery by remember { mutableStateOf("") }
    var lyricsDialogTrack by remember { mutableStateOf<AudioTrackItem?>(null) }
    var metadataDialogTrack by remember { mutableStateOf<AudioTrackItem?>(null) }
    var trackInfoDialogTarget by remember { mutableStateOf<AudioTrackItem?>(null) }
    var deleteTargetTrack by remember { mutableStateOf<AudioTrackItem?>(null) }

    val podcastTracks = remember(audioTracks, videoPodcastTracks, podcastResumeStates) {
        val audioPods = audioTracks.filter { it.isPodcast }
        (audioPods + videoPodcastTracks)
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<AudioTrackItem> { tr ->
                    maxOf(tr.lastPlayedAtMs, podcastResumeStates[tr.id]?.updatedAtMs ?: 0L)
                }
                    .thenByDescending { it.createdAtMs }
                    .thenBy { it.title.lowercase() },
            )
    }

    val q = searchQuery.trim()
    val displayedPodcasts = remember(podcastTracks, q) {
        if (q.isBlank()) {
            podcastTracks
        } else {
            podcastTracks.filter { tr ->
                tr.title.contains(q, ignoreCase = true) ||
                    tr.artist.orEmpty().contains(q, ignoreCase = true) ||
                    tr.album.orEmpty().contains(q, ignoreCase = true) ||
                    tr.folderLabel.orEmpty().contains(q, ignoreCase = true)
            }
        }
    }

    val accent = SubcolabColors.AccentPodcasts

    Column(modifier = Modifier.fillMaxSize()) {
        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            placeholder = { Text("Search podcasts, host, or show...", fontSize = 12.sp) },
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

        // Header Toolbar: Episode Count + Independent Podcast Playback Speed Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = accent.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Podcasts,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${displayedPodcasts.size} Episode${if (displayedPodcasts.size == 1) "" else "s"}",
                            color = accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (displayedPodcasts.isNotEmpty()) {
                    Text(
                        text = "Last played first",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.sp,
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

        PullToRefreshBox(
            isRefreshing = audioScanStatus.isScanning,
            onRefresh = onRescanAudio,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (displayedPodcasts.isEmpty()) {
                EmptyPodcastsPlaceholder(
                    isSearchFiltered = q.isNotBlank(),
                    onBrowseAudioTab = onBrowseAudioTab,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(displayedPodcasts, key = { it.id }) { track ->
                        val isCurrent = !track.isVideo && musicState.currentTrack?.id == track.id
                        val isPlaying = isCurrent && musicState.isPlaying
                        val resumeState = podcastResumeStates[track.id]
                        val savedPosMs = podcastPositionsMs[track.id] ?: track.resumePositionMs
                        val audioQueueList = remember(displayedPodcasts) { displayedPodcasts.filterNot { it.isVideo } }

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
                            onPrimaryAction = {
                                if (track.isVideo) {
                                    track.packId?.let { onPlayVideoPodcast(it) }
                                } else if (isCurrent) {
                                    onTogglePlayPause()
                                } else {
                                    onPlayTrack(track, audioQueueList)
                                }
                            },
                            onOpenCard = {
                                if (track.isVideo) {
                                    track.packId?.let { onPlayVideoPodcast(it) }
                                } else if (isCurrent) {
                                    onOpenNowPlayingSheet(0)
                                } else {
                                    onPlayTrack(track, audioQueueList)
                                }
                            },
                            onOpenInFfmpegEditor = { onOpenInFfmpegEditor(track) },
                            onPlayNext = {
                                onPlayNext(track)
                                Toast.makeText(context, "Playing next: ${track.title}", Toast.LENGTH_SHORT).show()
                            },
                            onAddToQueue = {
                                onAddToQueue(track)
                                Toast.makeText(context, "Added to Up Next", Toast.LENGTH_SHORT).show()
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
                    item { Spacer(modifier = Modifier.height(76.dp)) }
                }
            }
        }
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
        )
    }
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
    onPrimaryAction: () -> Unit,
    onOpenCard: () -> Unit,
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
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
                        track.year?.takeIf { it.isNotBlank() }?.let { add(it) }
                        if (track.hasLyrics) add("Transcript")
                    }.joinToString(" • ")
                    Text(
                        text = subMeta,
                        color = SubcolabColors.TextSecondary.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                        if (!track.isVideo) {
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
                        }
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
                        DropdownMenuItem(
                            text = { Text("Remove from Podcasts") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (track.isVideo) Icons.Default.Videocam else Icons.Default.MusicNote,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onRemoveFromPodcasts()
                            },
                        )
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
                    "Use the 3-dot menu on any track in Audio or Video in Videos -> Add to Podcasts. Episodes track resume positions automatically."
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
                track.year?.takeIf { it.isNotBlank() }?.let { InfoRow("Year", it) }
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

internal fun formatPodcastSpeedLabel(speed: Float): String {
    val rounded = ((speed * 100f).toInt() / 100f)
    return if (abs(rounded - rounded.toInt()) < 0.01f) {
        "${rounded.toInt()}.0x"
    } else if (abs(rounded * 10f - (rounded * 10f).toInt()) < 0.05f) {
        String.format(Locale.US, "%.1fx", rounded)
    } else {
        String.format(Locale.US, "%.2fx", rounded)
    }
}
