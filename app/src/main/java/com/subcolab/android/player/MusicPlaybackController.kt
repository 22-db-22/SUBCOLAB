package com.subcolab.android.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.data.SettingsRepository
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.RepeatMode
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.SubtitleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/**
 * Lightweight app-scoped background music player built on Android's native [MediaPlayer].
 * Supports .opus, .flac, .m4a, .aac, .mp3, .ogg, .wav with AudioFocus, WakeMode during playback,
 * interactive Up Next queue reordering/removal, shuffle/repeat, playback speed, and timed lyrics.
 */
class MusicPlaybackController(
    private val appContext: Context,
    private val privateStateStore: AppPrivateStateStore? = null,
    private val settingsRepo: SettingsRepository? = null,
) {

    companion object {
        private const val TAG = "MusicPlaybackCtrl"

        internal fun <T> moveItemInList(list: List<T>, fromIndex: Int, toIndex: Int): List<T> {
            if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return list
            val mutable = list.toMutableList()
            val item = mutable.removeAt(fromIndex)
            mutable.add(toIndex, item)
            return mutable
        }

        internal fun computeNextCurrentIndexAfterMove(
            currentIndex: Int,
            fromIndex: Int,
            toIndex: Int,
        ): Int {
            if (currentIndex < 0) return currentIndex
            return when {
                currentIndex == fromIndex -> toIndex
                fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
                fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
                else -> currentIndex
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(MusicPlaybackState())
    val state: StateFlow<MusicPlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var positionTickerJob: Job? = null
    private var lyricsLoadJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeAfterTransientLoss = false

    @Volatile
    private var onMusicSessionUpdated: ((MusicPlaybackState) -> Unit)? = null

    @Volatile
    private var onMusicSessionStopped: (() -> Unit)? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterTransientLoss = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_state.value.isPlaying) {
                    resumeAfterTransientLoss = true
                    pause()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeAfterTransientLoss) {
                    resumeAfterTransientLoss = false
                    resume()
                }
            }
        }
    }

    fun setServiceCallbacks(
        onUpdated: (MusicPlaybackState) -> Unit,
        onStopped: () -> Unit,
    ) {
        onMusicSessionUpdated = onUpdated
        onMusicSessionStopped = onStopped
        if (_state.value.isActiveSession) {
            onUpdated(_state.value)
        }
    }

    fun clearServiceCallbacks() {
        onMusicSessionUpdated = null
        onMusicSessionStopped = null
    }

    fun isSessionActive(): Boolean = _state.value.isActiveSession

    fun playTrack(track: AudioTrackItem, playlistQueue: List<AudioTrackItem> = listOf(track)) {
        persistCurrentPodcastPositionSnapshot()
        val cleanQueue = playlistQueue.ifEmpty { listOf(track) }
        val idx = cleanQueue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
        _state.update {
            it.copy(
                queue = cleanQueue,
                currentIndex = idx,
                currentTrack = cleanQueue[idx],
                statusNotice = null,
            )
        }
        loadAndStartTrack(cleanQueue[idx])
    }

    fun jumpToQueueIndex(index: Int) {
        persistCurrentPodcastPositionSnapshot()
        val q = _state.value.queue
        if (index !in q.indices) return
        val target = q[index]
        _state.update { it.copy(currentIndex = index, currentTrack = target, statusNotice = null) }
        loadAndStartTrack(target)
    }

    fun playNext(track: AudioTrackItem) {
        val cur = _state.value
        if (cur.queue.isEmpty() || cur.currentIndex < 0) {
            playTrack(track, listOf(track))
            return
        }
        val mutable = cur.queue.toMutableList()
        val insertPos = (cur.currentIndex + 1).coerceAtMost(mutable.size)
        // Avoid duplicating an upcoming entry if it is already queued after current
        val upcomingIdx = (insertPos until mutable.size).firstOrNull { mutable[it].id == track.id }
        if (upcomingIdx != null) {
            mutable.removeAt(upcomingIdx)
        }
        mutable.add(insertPos.coerceAtMost(mutable.size), track)
        _state.update { it.copy(queue = mutable, statusNotice = "Playing next: ${track.title}") }
        notifyService()
    }

    fun addToQueue(track: AudioTrackItem) {
        val cur = _state.value
        if (cur.queue.isEmpty() || cur.currentIndex < 0) {
            playTrack(track, listOf(track))
            return
        }
        val nextQueue = cur.queue + track
        _state.update { it.copy(queue = nextQueue, statusNotice = "Added to Up Next: ${track.title}") }
        notifyService()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val cur = _state.value
        if (fromIndex !in cur.queue.indices || toIndex !in cur.queue.indices || fromIndex == toIndex) return
        val reordered = moveItemInList(cur.queue, fromIndex, toIndex)
        val newCurrentIdx = computeNextCurrentIndexAfterMove(cur.currentIndex, fromIndex, toIndex)
        _state.update {
            it.copy(
                queue = reordered,
                currentIndex = newCurrentIdx,
                currentTrack = reordered.getOrNull(newCurrentIdx) ?: cur.currentTrack,
            )
        }
        notifyService()
    }

    fun removeQueueItem(index: Int) {
        val cur = _state.value
        if (index !in cur.queue.indices) return
        val mutable = cur.queue.toMutableList()
        mutable.removeAt(index)
        if (mutable.isEmpty()) {
            stopAndClear()
            return
        }
        if (index == cur.currentIndex) {
            val nextIdx = index.coerceAtMost(mutable.lastIndex)
            val nextTrack = mutable[nextIdx]
            _state.update { it.copy(queue = mutable, currentIndex = nextIdx, currentTrack = nextTrack) }
            loadAndStartTrack(nextTrack)
        } else {
            val adjustedIdx = if (index < cur.currentIndex) cur.currentIndex - 1 else cur.currentIndex
            _state.update { it.copy(queue = mutable, currentIndex = adjustedIdx) }
            notifyService()
        }
    }

    fun togglePlayPause() {
        val st = _state.value
        if (st.currentTrack == null) return
        if (st.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    fun pause() {
        val mp = mediaPlayer ?: return
        runCatching {
            if (mp.isPlaying) mp.pause()
        }
        val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = true,
                positionMs = pos,
            )
        }
        savePodcastResumeForTrack(_state.value.currentTrack, pos, _state.value.durationMs)
        stopTicker()
        notifyService()
    }

    fun resume() {
        val cur = _state.value
        val mp = mediaPlayer
        if (mp == null) {
            cur.currentTrack?.let { loadAndStartTrack(it) }
            return
        }
        if (!cur.isPrepared) return
        requestAudioFocus()
        runCatching {
            mp.start()
            applySpeedInternal(mp, cur.playbackSpeed)
            _state.update { it.copy(isPlaying = true, isPaused = false, statusNotice = null) }
            startTicker()
            notifyService()
        }.onFailure { err ->
            AppLogger.w(TAG, "Resume failed (${err.message}); reloading track")
            cur.currentTrack?.let { loadAndStartTrack(it) }
        }
    }

    fun seekTo(positionMs: Long) {
        val mp = mediaPlayer ?: return
        if (!_state.value.isPrepared) return
        val maxMs = _state.value.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = positionMs.coerceIn(0L, maxMs)
        runCatching {
            mp.seekTo(target.toInt())
            _state.update { it.copy(positionMs = target) }
            savePodcastResumeForTrack(_state.value.currentTrack, target, _state.value.durationMs)
            notifyService()
        }
    }

    fun next(autoAdvance: Boolean = false) {
        if (!autoAdvance) {
            persistCurrentPodcastPositionSnapshot()
        }
        val cur = _state.value
        val q = cur.queue
        if (q.isEmpty()) return

        if (autoAdvance && cur.repeatMode == RepeatMode.ONE && cur.currentIndex in q.indices) {
            seekTo(0L)
            resume()
            return
        }

        val nextIdx = when {
            cur.isShuffle && q.size > 1 -> {
                var candidate = Random.nextInt(q.size)
                var guard = 0
                while (candidate == cur.currentIndex && guard < 8) {
                    candidate = Random.nextInt(q.size)
                    guard++
                }
                candidate
            }
            cur.currentIndex + 1 < q.size -> cur.currentIndex + 1
            cur.repeatMode == RepeatMode.ALL -> 0
            !autoAdvance -> 0
            else -> {
                pause()
                seekTo(0L)
                return
            }
        }
        val nextTrack = q[nextIdx]
        _state.update { it.copy(currentIndex = nextIdx, currentTrack = nextTrack, statusNotice = null) }
        loadAndStartTrack(nextTrack)
    }

    fun previous() {
        val cur = _state.value
        val q = cur.queue
        if (q.isEmpty()) return
        if (cur.positionMs > 4_000L && cur.isPrepared) {
            seekTo(0L)
            return
        }
        persistCurrentPodcastPositionSnapshot()
        val prevIdx = when {
            cur.currentIndex - 1 >= 0 -> cur.currentIndex - 1
            q.isNotEmpty() -> q.lastIndex
            else -> return
        }
        val prevTrack = q[prevIdx]
        _state.update { it.copy(currentIndex = prevIdx, currentTrack = prevTrack, statusNotice = null) }
        loadAndStartTrack(prevTrack)
    }

    fun toggleShuffle() {
        _state.update { it.copy(isShuffle = !it.isShuffle) }
        notifyService()
    }

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _state.update { it.copy(repeatMode = next) }
        notifyService()
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        _state.update { it.copy(playbackSpeed = clamped) }
        mediaPlayer?.let { mp ->
            if (_state.value.isPrepared && _state.value.isPlaying) {
                applySpeedInternal(mp, clamped)
            }
        }
    }

    fun updateTrackMetadataIfPresent(packId: String, newTitle: String, lyricsPath: String? = null) {
        val cur = _state.value
        val updatedQueue = cur.queue.map { tr ->
            if (tr.packId == packId) {
                tr.copy(title = newTitle, lyricsPath = lyricsPath ?: tr.lyricsPath)
            } else tr
        }
        val updatedCurrent = if (cur.currentTrack?.packId == packId) {
            cur.currentTrack.copy(title = newTitle, lyricsPath = lyricsPath ?: cur.currentTrack.lyricsPath)
        } else cur.currentTrack
        _state.update { it.copy(queue = updatedQueue, currentTrack = updatedCurrent) }
        if (lyricsPath != null && updatedCurrent?.packId == packId) {
            loadLyricsAsync(lyricsPath)
        }
        if (cur.isActiveSession) notifyService()
    }

    fun updateEditedTrackMetadata(oldTrack: AudioTrackItem, updatedTrack: AudioTrackItem) {
        fun matches(tr: AudioTrackItem): Boolean =
            tr.id == oldTrack.id ||
                (!oldTrack.packId.isNullOrBlank() && tr.packId == oldTrack.packId) ||
                tr.uriString == oldTrack.uriString

        val cur = _state.value
        var changed = false
        val updatedQueue = cur.queue.map { tr ->
            if (matches(tr)) {
                changed = true
                tr.copy(
                    title = updatedTrack.title,
                    artist = updatedTrack.artist,
                    album = updatedTrack.album,
                    year = updatedTrack.year,
                    uriString = updatedTrack.uriString,
                )
            } else tr
        }
        val updatedCurrent = cur.currentTrack?.let { ct ->
            if (matches(ct)) {
                changed = true
                ct.copy(
                    title = updatedTrack.title,
                    artist = updatedTrack.artist,
                    album = updatedTrack.album,
                    year = updatedTrack.year,
                    uriString = updatedTrack.uriString,
                )
            } else ct
        }
        if (changed) {
            _state.update { it.copy(queue = updatedQueue, currentTrack = updatedCurrent) }
            if (cur.isActiveSession) notifyService()
        }
    }

    fun clearNotice() {
        _state.update { it.copy(statusNotice = null) }
    }

    fun syncTrackLibraryPrefs(prefs: LibraryPrefsState) {
        val cur = _state.value
        if (cur.queue.isEmpty() && cur.currentTrack == null) return
        val updatedQueue = cur.queue.mapNotNull { tr ->
            val keys = AppPrivateStateStore.buildTrackMatchKeys(tr)
            if (keys.any { it in prefs.hiddenAudioKeys }) {
                null
            } else {
                val isPod = keys.any { it in prefs.podcastKeys }
                val metaOverride = AudioLibraryHelpers.findMetadataOverride(keys, prefs.metadataOverrides)
                val withMeta = AudioLibraryHelpers.applyMetadataOverride(tr, metaOverride)
                withMeta.copy(isPodcast = isPod, matchKeys = keys)
            }
        }
        val curTrack = cur.currentTrack
        val curIsHidden = curTrack != null &&
            AppPrivateStateStore.buildTrackMatchKeys(curTrack).any { it in prefs.hiddenAudioKeys }
        if (curIsHidden) {
            if (updatedQueue.isEmpty()) {
                stopAndClear()
            } else {
                val nextIdx = cur.currentIndex.coerceIn(0, updatedQueue.lastIndex)
                val nextTr = updatedQueue[nextIdx]
                _state.update { it.copy(queue = updatedQueue, currentIndex = nextIdx, currentTrack = nextTr) }
                loadAndStartTrack(nextTr)
            }
            return
        }
        val updatedCurrent = updatedQueue.getOrNull(
            updatedQueue.indexOfFirst { it.id == curTrack?.id },
        ) ?: curTrack?.let { tr ->
            val keys = AppPrivateStateStore.buildTrackMatchKeys(tr)
            val metaOverride = AudioLibraryHelpers.findMetadataOverride(keys, prefs.metadataOverrides)
            AudioLibraryHelpers.applyMetadataOverride(tr, metaOverride)
                .copy(isPodcast = keys.any { it in prefs.podcastKeys }, matchKeys = keys)
        }
        val newIdx = updatedCurrent?.let { uc -> updatedQueue.indexOfFirst { it.id == uc.id } }?.takeIf { it >= 0 }
            ?: cur.currentIndex.coerceIn(-1, updatedQueue.lastIndex)
        _state.update {
            it.copy(
                queue = updatedQueue,
                currentIndex = newIdx,
                currentTrack = updatedCurrent,
            )
        }
        if (cur.isActiveSession && updatedCurrent != curTrack) {
            notifyService()
        }
    }

    fun removeHiddenTrackMatching(keys: Set<String>) {
        if (keys.isEmpty()) return
        val cur = _state.value
        if (cur.queue.isEmpty() && cur.currentTrack == null) return
        val remaining = cur.queue.filterNot { tr ->
            AppPrivateStateStore.buildTrackMatchKeys(tr).any { it in keys }
        }
        val currentHidden = cur.currentTrack?.let { tr ->
            AppPrivateStateStore.buildTrackMatchKeys(tr).any { it in keys }
        } == true
        if (currentHidden) {
            if (remaining.isEmpty()) {
                stopAndClear()
            } else {
                val nextIdx = cur.currentIndex.coerceIn(0, remaining.lastIndex)
                val nextTr = remaining[nextIdx]
                _state.update { it.copy(queue = remaining, currentIndex = nextIdx, currentTrack = nextTr) }
                loadAndStartTrack(nextTr)
            }
        } else if (remaining.size != cur.queue.size) {
            val newIdx = cur.currentTrack?.let { ct -> remaining.indexOfFirst { it.id == ct.id } } ?: -1
            _state.update { it.copy(queue = remaining, currentIndex = newIdx) }
            notifyService()
        }
    }

    fun removeTrackMatching(
        trackId: String? = null,
        packId: String? = null,
        uriString: String? = null,
    ) {
        if (trackId.isNullOrBlank() && packId.isNullOrBlank() && uriString.isNullOrBlank()) return
        val cur = _state.value
        if (cur.queue.isEmpty() && cur.currentTrack == null) return
        fun matches(tr: AudioTrackItem): Boolean {
            if (!trackId.isNullOrBlank() && tr.id == trackId) return true
            if (!packId.isNullOrBlank() && tr.packId == packId) return true
            if (!uriString.isNullOrBlank() && tr.uriString == uriString) return true
            return false
        }
        val remaining = cur.queue.filterNot(::matches)
        val currentRemoved = cur.currentTrack?.let(::matches) == true
        if (currentRemoved) {
            if (remaining.isEmpty()) {
                stopAndClear()
            } else {
                val nextIdx = cur.currentIndex.coerceIn(0, remaining.lastIndex)
                val nextTr = remaining[nextIdx]
                _state.update { it.copy(queue = remaining, currentIndex = nextIdx, currentTrack = nextTr) }
                loadAndStartTrack(nextTr)
            }
        } else if (remaining.size != cur.queue.size) {
            val newIdx = cur.currentTrack?.let { ct -> remaining.indexOfFirst { it.id == ct.id } } ?: -1
            _state.update { it.copy(queue = remaining, currentIndex = newIdx) }
            notifyService()
        }
    }

    fun stopAndClear() {
        persistCurrentPodcastPositionSnapshot()
        stopTicker()
        lyricsLoadJob?.cancel()
        releasePlayer()
        abandonAudioFocus()
        _state.value = MusicPlaybackState()
        onMusicSessionStopped?.invoke()
    }

    private fun loadAndStartTrack(track: AudioTrackItem) {
        stopTicker()
        releasePlayer()
        loadLyricsAsync(track.lyricsPath)

        _state.update {
            it.copy(
                currentTrack = track,
                isPrepared = false,
                isPreparing = true,
                isPlaying = false,
                isPaused = false,
                positionMs = 0L,
                durationMs = track.durationMs.coerceAtLeast(0L),
                statusNotice = null,
            )
        }
        requestAudioFocus()

        val speed = _state.value.playbackSpeed
        val mp = MediaPlayer()
        mediaPlayer = mp
        mp.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        mp.setWakeMode(appContext, PowerManager.PARTIAL_WAKE_LOCK)

        mp.setOnPreparedListener { player ->
            if (mediaPlayer !== player) return@setOnPreparedListener
            val durMs = runCatching { player.duration.toLong() }.getOrDefault(track.durationMs).coerceAtLeast(0L)
            val resumePosMs = resolveInitialPodcastResumeMs(track, durMs)
            runCatching {
                if (resumePosMs > 0L) {
                    player.seekTo(resumePosMs.toInt())
                }
                player.start()
                applySpeedInternal(player, speed)
            }
            _state.update {
                it.copy(
                    isPrepared = true,
                    isPreparing = false,
                    isPlaying = true,
                    isPaused = false,
                    durationMs = durMs,
                    positionMs = resumePosMs,
                )
            }
            startTicker()
            notifyService()
        }

        mp.setOnCompletionListener { player ->
            if (mediaPlayer !== player) return@setOnCompletionListener
            savePodcastResumeForTrack(track, 0L, track.durationMs)
            next(autoAdvance = true)
        }

        mp.setOnErrorListener { player, what, extra ->
            if (mediaPlayer !== player) return@setOnErrorListener true
            AppLogger.w(TAG, "MediaPlayer error what=$what extra=$extra uri=${track.uriString}")
            _state.update {
                it.copy(
                    isPlaying = false,
                    isPaused = false,
                    isPrepared = false,
                    isPreparing = false,
                    statusNotice = "Cannot play track (${track.title})",
                )
            }
            stopTicker()
            notifyService()
            true
        }

        scope.launch {
            val preparedOk = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(track.uriString)
                    when {
                        track.filePath != null && File(track.filePath).exists() -> {
                            mp.setDataSource(track.filePath)
                        }
                        uri.scheme == "content" -> {
                            mp.setDataSource(appContext, uri)
                        }
                        uri.scheme == "file" -> {
                            mp.setDataSource(uri.path ?: track.uriString)
                        }
                        else -> {
                            mp.setDataSource(track.uriString)
                        }
                    }
                    mp.prepareAsync()
                    true
                }.onFailure { err ->
                    AppLogger.e(TAG, "Failed to open audio dataSource: ${err.message}")
                }.getOrDefault(false)
            }
            if (!preparedOk && mediaPlayer === mp) {
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isPaused = false,
                        isPreparing = false,
                        statusNotice = "Audio file missing or unreadable",
                    )
                }
                releasePlayer()
                notifyService()
            }
        }
    }

    private fun loadLyricsAsync(lyricsPath: String?) {
        lyricsLoadJob?.cancel()
        if (lyricsPath.isNullOrBlank()) {
            _state.update { it.copy(lyrics = emptyList()) }
            return
        }
        lyricsLoadJob = scope.launch {
            val loaded: List<LyricsLine> = withContext(Dispatchers.IO) {
                SubtitleManager.loadLyricsFromFile(File(lyricsPath))
            }
            _state.update { it.copy(lyrics = loaded) }
        }
    }

    private fun startTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            var lastSavedAtMs = 0L
            while (true) {
                val mp = mediaPlayer
                if (mp != null && _state.value.isPrepared && _state.value.isPlaying) {
                    val pos = runCatching { mp.currentPosition.toLong() }.getOrNull()
                    val dur = runCatching { mp.duration.toLong() }.getOrNull()
                    if (pos != null) {
                        val safePos = pos.coerceAtLeast(0L)
                        val resolvedDur = dur?.takeIf { it > 0L } ?: _state.value.durationMs
                        _state.update { st ->
                            st.copy(
                                positionMs = safePos,
                                durationMs = resolvedDur,
                            )
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastSavedAtMs >= 4_000L) {
                            lastSavedAtMs = now
                            savePodcastResumeForTrack(_state.value.currentTrack, safePos, resolvedDur)
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    private fun resolveInitialPodcastResumeMs(track: AudioTrackItem, preparedDurationMs: Long): Long {
        if (settingsRepo?.settings?.value?.podcastAutoResumeEnabled == false) return 0L
        val store = privateStateStore ?: return 0L
        val keys = AppPrivateStateStore.buildTrackMatchKeys(track)
        val isPod = track.isPodcast || store.isTrackPodcast(keys)
        if (!isPod) return 0L
        val saved = store.getPodcastResume(keys) ?: return 0L
        val effectiveDur = maxOf(preparedDurationMs, saved.durationMs, track.durationMs)
        return AppPrivateStateStore.resolveValidResumePositionMs(saved.positionMs, effectiveDur)
    }

    private fun persistCurrentPodcastPositionSnapshot() {
        val st = _state.value
        val track = st.currentTrack ?: return
        if (!st.isPrepared) return
        val livePos = mediaPlayer?.let { runCatching { it.currentPosition.toLong() }.getOrNull() } ?: st.positionMs
        savePodcastResumeForTrack(track, livePos, st.durationMs)
    }

    private fun savePodcastResumeForTrack(track: AudioTrackItem?, positionMs: Long, durationMs: Long) {
        if (settingsRepo?.settings?.value?.podcastAutoResumeEnabled == false) return
        val store = privateStateStore ?: return
        if (track == null) return
        val keys = AppPrivateStateStore.buildTrackMatchKeys(track)
        if (track.isPodcast || store.isTrackPodcast(keys)) {
            store.savePodcastResume(keys, positionMs, durationMs)
        }
    }

    private fun stopTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun releasePlayer() {
        val old = mediaPlayer
        mediaPlayer = null
        if (old != null) {
            runCatching { old.reset() }
            runCatching { old.release() }
        }
    }

    private fun applySpeedInternal(mp: MediaPlayer, speed: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val params = mp.playbackParams
                params.speed = speed
                mp.playbackParams = params
            }
        }
    }

    private fun requestAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setOnAudioFocusChangeListener(audioFocusListener)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                )
            }
        }
    }

    private fun abandonAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(audioFocusListener)
            }
        }
    }

    private fun notifyService() {
        val st = _state.value
        if (st.isActiveSession) {
            onMusicSessionUpdated?.invoke(st)
        }
    }
}
