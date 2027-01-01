package com.subcolab.android.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.subcolab.android.SubcolabApp
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.data.SettingsRepository
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.AudiobookEngineHelpers
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.ListeningHistoryReason
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.RepeatMode
import com.subcolab.android.model.SleepTimerPreset
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.SubtitleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
        @androidx.annotation.VisibleForTesting
        internal const val PODCAST_CHECKPOINT_INTERVAL_MS = 15_000L
        @androidx.annotation.VisibleForTesting
        internal const val PODCAST_AUTO_REWIND_MS = 2_500L
        private const val TICK_LYRICS_FG_MS = 300L
        private const val TICK_ACTIVE_UI_MS = 1_000L
        private const val TICK_IDLE_BG_MS = 60_000L
        const val SKIP_STEP_MS = 10_000L

        enum class QueueMediaType {
            AUDIO,
            VIDEO,
        }

        enum class PlayNextOutcome {
            PLAYING_NOW,
            ALREADY_PLAYING,
            INSERTED_NEXT,
            MOVED_NEXT,
            ADDED_TO_END,
        }

        data class QueueMutationResult(
            val queue: List<AudioTrackItem>,
            val currentIndex: Int,
            val outcome: PlayNextOutcome,
            val notice: String,
        )

        /**
         * Canonical unified queue identity key spanning audio tracks and video podcasts
         * across root, folders, and nested subfolders.
         */
        fun canonicalQueueKey(track: AudioTrackItem): String {
            return if (track.isVideo && !track.packId.isNullOrBlank()) {
                "vpod:${track.packId.trim()}"
            } else {
                "audio:${track.id.trim()}"
            }
        }

        fun queueMediaTypeOf(track: AudioTrackItem): QueueMediaType {
            return if (track.isVideo) QueueMediaType.VIDEO else QueueMediaType.AUDIO
        }

        /**
         * Resolves a track strictly against the full unified podcast library (audio + video,
         * root + folders + nested subfolders) — never scoped to an open folder.
         */
        fun resolveGlobalPodcastTrack(
            keyOrId: String,
            allPodcastTracks: List<AudioTrackItem>,
        ): AudioTrackItem? {
            val clean = keyOrId.trim()
            if (clean.isEmpty()) return null
            return allPodcastTracks.firstOrNull { canonicalQueueKey(it) == clean }
                ?: allPodcastTracks.firstOrNull { it.id == clean }
                ?: allPodcastTracks.firstOrNull { !it.packId.isNullOrBlank() && (it.packId == clean || "vpod:${it.packId}" == clean || "vpack:${it.packId}" == clean) }
                ?: allPodcastTracks.firstOrNull { clean in it.matchKeys }
        }

        fun applyPlayNext(
            queue: List<AudioTrackItem>,
            currentIndex: Int,
            track: AudioTrackItem,
        ): QueueMutationResult {
            if (queue.isEmpty() || currentIndex !in queue.indices) {
                return QueueMutationResult(
                    queue = listOf(track),
                    currentIndex = 0,
                    outcome = PlayNextOutcome.PLAYING_NOW,
                    notice = "Playing: ${track.title}",
                )
            }
            val targetKey = canonicalQueueKey(track)
            val currentKey = canonicalQueueKey(queue[currentIndex])
            if (targetKey == currentKey) {
                return QueueMutationResult(
                    queue = queue,
                    currentIndex = currentIndex,
                    outcome = PlayNextOutcome.ALREADY_PLAYING,
                    notice = "Already playing",
                )
            }
            val mutable = queue.toMutableList()
            val insertAfterIdx = currentIndex + 1
            val upcomingIdx = (insertAfterIdx until mutable.size).firstOrNull {
                canonicalQueueKey(mutable[it]) == targetKey
            }
            if (upcomingIdx != null) {
                mutable.removeAt(upcomingIdx)
                mutable.add(insertAfterIdx.coerceAtMost(mutable.size), track)
                return QueueMutationResult(
                    queue = mutable,
                    currentIndex = currentIndex,
                    outcome = PlayNextOutcome.MOVED_NEXT,
                    notice = "Playing next: ${track.title}",
                )
            }
            val earlierIdx = (0 until currentIndex).firstOrNull {
                canonicalQueueKey(mutable[it]) == targetKey
            }
            if (earlierIdx != null) {
                mutable.removeAt(earlierIdx)
                val adjustedCurrentIdx = currentIndex - 1
                mutable.add((adjustedCurrentIdx + 1).coerceAtMost(mutable.size), track)
                return QueueMutationResult(
                    queue = mutable,
                    currentIndex = adjustedCurrentIdx,
                    outcome = PlayNextOutcome.MOVED_NEXT,
                    notice = "Playing next: ${track.title}",
                )
            }
            mutable.add(insertAfterIdx.coerceAtMost(mutable.size), track)
            return QueueMutationResult(
                queue = mutable,
                currentIndex = currentIndex,
                outcome = PlayNextOutcome.INSERTED_NEXT,
                notice = "Playing next: ${track.title}",
            )
        }

        fun applyAddToQueue(
            queue: List<AudioTrackItem>,
            currentIndex: Int,
            track: AudioTrackItem,
        ): QueueMutationResult {
            if (queue.isEmpty() || currentIndex !in queue.indices) {
                return QueueMutationResult(
                    queue = listOf(track),
                    currentIndex = 0,
                    outcome = PlayNextOutcome.PLAYING_NOW,
                    notice = "Playing: ${track.title}",
                )
            }
            val targetKey = canonicalQueueKey(track)
            if (queue.any { canonicalQueueKey(it) == targetKey }) {
                val curKey = canonicalQueueKey(queue[currentIndex])
                return QueueMutationResult(
                    queue = queue,
                    currentIndex = currentIndex,
                    outcome = if (targetKey == curKey) PlayNextOutcome.ALREADY_PLAYING else PlayNextOutcome.ADDED_TO_END,
                    notice = if (targetKey == curKey) "Already playing" else "Already in Up Next: ${track.title}",
                )
            }
            return QueueMutationResult(
                queue = queue + track,
                currentIndex = currentIndex,
                outcome = PlayNextOutcome.ADDED_TO_END,
                notice = "Added to Up Next: ${track.title}",
            )
        }

        /**
         * Clamps relative seek target to `[0L, durationMs]`, guarding `durationMs <= 0L`
         * and preventing Long overflow.
         */
        fun computeSeekTargetMs(
            currentPositionMs: Long,
            durationMs: Long,
            deltaMs: Long,
        ): Long {
            if (durationMs <= 0L) return 0L
            val base = currentPositionMs.coerceIn(0L, durationMs)
            return when {
                deltaMs >= 0L -> if (deltaMs > durationMs - base) durationMs else base + deltaMs
                deltaMs == Long.MIN_VALUE -> 0L
                else -> if (-deltaMs > base) 0L else base + deltaMs
            }
        }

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

    private val initialMusicSpeed = privateStateStore?.libraryPrefs?.value?.musicPlaybackSpeed ?: 1.0f
    private val initialPodcastSpeed = privateStateStore?.libraryPrefs?.value?.podcastPlaybackSpeed ?: 1.0f

    @Volatile
    private var musicPlaybackSpeed: Float = initialMusicSpeed

    @Volatile
    private var podcastPlaybackSpeed: Float = initialPodcastSpeed

    private val _state = MutableStateFlow(MusicPlaybackState(playbackSpeed = initialMusicSpeed))
    val state: StateFlow<MusicPlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepTimerDeadlineMs: Long = 0L
    private var sleepTimerPreset: SleepTimerPreset = SleepTimerPreset.OFF
    private var lastListenedTickMs: Long = 0L
    private var lyricsLoadJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeAfterTransientLoss = false
    private var isNoisyReceiverRegistered = false
    private val tickerWakeChannel = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var onMusicSessionUpdated: ((MusicPlaybackState) -> Unit)? = null

    @Volatile
    private var onMusicSessionStopped: (() -> Unit)? = null

    @Volatile
    private var onOpenVideoPodcastTrack: ((AudioTrackItem) -> Boolean)? = null

    @Volatile
    private var lastManualSeekAtMs: Long = 0L

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (_state.value.isPlaying) {
                    pause()
                }
                flushPodcastCheckpoint(flushDisk = true)
            }
        }
    }

    init {
        scope.launch {
            combine(
                SubcolabApp.isAppInForegroundFlow,
                SubcolabApp.isLyricsUiActiveFlow,
                SubcolabApp.isFloatingOverlayVisibleFlow,
            ) { inFg, lyricsActive, overlayVisible ->
                Triple(inFg, lyricsActive, overlayVisible)
            }
                .distinctUntilChanged()
                .collect { (inFg, lyricsActive, overlayVisible) ->
                    if (inFg || lyricsActive || overlayVisible) {
                        syncPositionImmediately()
                    }
                    tickerWakeChannel.trySend(Unit)
                }
        }
    }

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

    fun setVideoPodcastHandoffCallback(handler: ((AudioTrackItem) -> Boolean)?) {
        onOpenVideoPodcastTrack = handler
    }

    fun isSessionActive(): Boolean = _state.value.isActiveSession

    fun playTrack(track: AudioTrackItem, playlistQueue: List<AudioTrackItem> = listOf(track)) {
        persistCurrentPodcastPositionSnapshot()
        val cleanQueue = playlistQueue.ifEmpty { listOf(track) }
        val targetKey = canonicalQueueKey(track)
        val idx = cleanQueue.indexOfFirst { canonicalQueueKey(it) == targetKey }.takeIf { it >= 0 } ?: 0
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

    /**
     * Restores the last playing item from cold-launch state strictly in a PAUSED,
     * ready-to-resume UI state without allocating MediaPlayer, requesting AudioFocus,
     * or auto-playing audio. Tapping Play triggers [resume], which lazily loads & plays.
     */
    fun restorePausedTrack(
        track: AudioTrackItem,
        positionMs: Long = 0L,
        durationMs: Long = track.durationMs,
    ) {
        if (_state.value.currentTrack != null || _state.value.isPlaying) return
        val safeDuration = maxOf(durationMs, track.durationMs).coerceAtLeast(0L)
        val safePos = if (safeDuration > 0L) positionMs.coerceIn(0L, safeDuration) else positionMs.coerceAtLeast(0L)
        val speed = resolveSpeedForTrack(track)
        _state.update {
            it.copy(
                queue = listOf(track),
                currentIndex = 0,
                currentTrack = track,
                isPrepared = false,
                isPreparing = false,
                isPlaying = false,
                isPaused = true,
                positionMs = safePos,
                durationMs = safeDuration,
                playbackSpeed = speed,
                statusNotice = null,
            )
        }
        loadLyricsAsync(track.lyricsPath)
    }

    fun jumpToQueueIndex(index: Int) {
        persistCurrentPodcastPositionSnapshot()
        val q = _state.value.queue
        if (index !in q.indices) return
        val target = q[index]
        _state.update { it.copy(currentIndex = index, currentTrack = target, statusNotice = null) }
        loadAndStartTrack(target)
    }

    fun playNext(track: AudioTrackItem): PlayNextOutcome {
        val cur = _state.value
        val result = applyPlayNext(cur.queue, cur.currentIndex, track)
        when (result.outcome) {
            PlayNextOutcome.PLAYING_NOW -> {
                playTrack(track, result.queue)
            }
            PlayNextOutcome.ALREADY_PLAYING -> {
                _state.update { it.copy(statusNotice = result.notice) }
            }
            PlayNextOutcome.INSERTED_NEXT,
            PlayNextOutcome.MOVED_NEXT,
            PlayNextOutcome.ADDED_TO_END,
            -> {
                _state.update {
                    it.copy(
                        queue = result.queue,
                        currentIndex = result.currentIndex,
                        statusNotice = result.notice,
                    )
                }
                notifyService()
            }
        }
        return result.outcome
    }

    fun addToQueue(track: AudioTrackItem): PlayNextOutcome {
        val cur = _state.value
        val result = applyAddToQueue(cur.queue, cur.currentIndex, track)
        when (result.outcome) {
            PlayNextOutcome.PLAYING_NOW -> {
                playTrack(track, result.queue)
            }
            PlayNextOutcome.ALREADY_PLAYING -> {
                _state.update { it.copy(statusNotice = result.notice) }
            }
            else -> {
                _state.update {
                    it.copy(
                        queue = result.queue,
                        currentIndex = result.currentIndex,
                        statusNotice = result.notice,
                    )
                }
                notifyService()
            }
        }
        return result.outcome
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

    fun syncPositionImmediately() {
        scope.launch {
            val mp = mediaPlayer ?: return@launch
            val st = _state.value
            if (!st.isPrepared) return@launch
            val pos = runCatching { mp.currentPosition.toLong() }.getOrNull()?.coerceAtLeast(0L) ?: return@launch
            val dur = runCatching { mp.duration.toLong() }.getOrNull()?.takeIf { it > 0L } ?: st.durationMs
            _state.update { it.copy(positionMs = pos, durationMs = dur) }
            tickerWakeChannel.trySend(Unit)
        }
    }

    fun flushPodcastCheckpoint(flushDisk: Boolean = false) {
        persistCurrentPodcastPositionSnapshot()
        if (flushDisk) {
            privateStateStore?.flushLibraryPrefsBlocking()
        }
    }

    fun pause() {
        val mp = mediaPlayer ?: return
        val wasPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
        runCatching {
            if (wasPlaying) mp.pause()
        }
        val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs).coerceAtLeast(0L)
        cancelSleepTimer(resetPreset = false)
        restorePlayerVolumeSafely(mp)
        val curTrack = _state.value.currentTrack
        val abookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(curTrack)
        if (abookId != null) {
            privateStateStore?.recordAudiobookHistory(
                bookId = abookId,
                chapterIndex = _state.value.activeAudiobookChapterIndex,
                timestampMs = pos,
                reason = ListeningHistoryReason.PAUSE,
            )
        }
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = true,
                positionMs = pos,
            )
        }
        savePodcastResumeForTrack(curTrack, pos, _state.value.durationMs)
        unregisterBecomingNoisyReceiver()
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
        registerBecomingNoisyReceiver()
        runCatching {
            val track = cur.currentTrack
            val abookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(track)
            val isPod = track != null && isTrackPodcast(track)
            val currentPos = runCatching { mp.currentPosition.toLong() }.getOrDefault(cur.positionMs).coerceAtLeast(0L)
            val targetPos = when {
                abookId != null && cur.isPaused && currentPos > 0L -> {
                    val rewindSec = privateStateStore?.libraryPrefs?.value?.audiobookSettings?.autoRewindSec ?: 5
                    val rewound = AudiobookEngineHelpers.applyAutoRewind(currentPos, rewindSec)
                    runCatching { mp.seekTo(rewound.toInt()) }
                    rewound
                }
                isPod && cur.isPaused && currentPos > 0L -> {
                    val rewound = (currentPos - PODCAST_AUTO_REWIND_MS).coerceAtLeast(0L)
                    runCatching { mp.seekTo(rewound.toInt()) }
                    rewound
                }
                else -> currentPos
            }
            val speed = resolveSpeedForTrack(track)
            restorePlayerVolumeSafely(mp)
            mp.start()
            applySpeedInternal(mp, speed)
            syncVolumeBoostForCurrentPlayer(mp, isAudiobook = abookId != null)
            lastListenedTickMs = System.currentTimeMillis()
            if (abookId != null) {
                privateStateStore?.recordAudiobookHistory(
                    bookId = abookId,
                    chapterIndex = cur.activeAudiobookChapterIndex,
                    timestampMs = targetPos,
                    reason = ListeningHistoryReason.PLAY,
                )
            }
            _state.update {
                it.copy(
                    isPlaying = true,
                    isPaused = false,
                    positionMs = targetPos,
                    playbackSpeed = speed,
                    statusNotice = null,
                )
            }
            startTicker()
            if (sleepTimerPreset != SleepTimerPreset.OFF) {
                startSleepTimerJob()
            }
            notifyService()
        }.onFailure { err ->
            AppLogger.w(TAG, "Resume failed (${err.message}); reloading track")
            cur.currentTrack?.let { loadAndStartTrack(it) }
        }
    }

    fun seekTo(positionMs: Long) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { seekTo(positionMs) }
            return
        }
        val mp = mediaPlayer ?: return
        val st = _state.value
        if (!st.isPrepared) return
        val liveDur = runCatching { mp.duration.toLong() }.getOrNull()?.takeIf { it > 0L } ?: st.durationMs
        val target = if (liveDur > 0L) positionMs.coerceIn(0L, liveDur) else 0L
        val priorPos = runCatching { mp.currentPosition.toLong() }.getOrDefault(st.positionMs).coerceAtLeast(0L)
        lastManualSeekAtMs = System.currentTimeMillis()
        val abookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(st.currentTrack)
        if (abookId != null && kotlin.math.abs(target - priorPos) >= 2_000L) {
            privateStateStore?.recordAudiobookHistory(
                bookId = abookId,
                chapterIndex = st.activeAudiobookChapterIndex,
                timestampMs = priorPos,
                reason = ListeningHistoryReason.SEEK,
            )
        }
        runCatching {
            mp.seekTo(target.toInt())
            _state.update { it.copy(positionMs = target, durationMs = liveDur) }
            savePodcastResumeForTrack(_state.value.currentTrack, target, liveDur)
            notifyService()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { seekBy(deltaMs) }
            return
        }
        val mp = mediaPlayer ?: return
        val st = _state.value
        if (!st.isPrepared) return
        val liveDur = runCatching { mp.duration.toLong() }.getOrNull()?.takeIf { it > 0L } ?: st.durationMs
        val now = System.currentTimeMillis()
        val basePos = if (now - lastManualSeekAtMs < 600L) {
            st.positionMs
        } else {
            runCatching { mp.currentPosition.toLong() }.getOrNull()?.takeIf { it >= 0L } ?: st.positionMs
        }
        val target = computeSeekTargetMs(currentPositionMs = basePos, durationMs = liveDur, deltaMs = deltaMs)
        lastManualSeekAtMs = now
        runCatching {
            mp.seekTo(target.toInt())
            _state.update { it.copy(positionMs = target, durationMs = liveDur) }
            savePodcastResumeForTrack(_state.value.currentTrack, target, liveDur)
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
                val dur = _state.value.durationMs
                runCatching {
                    mediaPlayer?.let { mp ->
                        if (mp.isPlaying) mp.pause()
                        mp.seekTo(0)
                    }
                }
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isPaused = true,
                        positionMs = 0L,
                        durationMs = dur,
                    )
                }
                unregisterBecomingNoisyReceiver()
                stopTicker()
                notifyService()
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
        val curTrack = _state.value.currentTrack
        val abookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(curTrack)
        val isPod = curTrack != null && isTrackPodcast(curTrack)
        when {
            abookId != null -> {
                privateStateStore?.setAudiobookPlaybackSpeed(abookId, clamped)
            }
            isPod -> {
                podcastPlaybackSpeed = clamped
                privateStateStore?.setPodcastPlaybackSpeed(clamped)
            }
            else -> {
                musicPlaybackSpeed = clamped
                privateStateStore?.setMusicPlaybackSpeed(clamped)
            }
        }
        _state.update { it.copy(playbackSpeed = clamped) }
        mediaPlayer?.let { mp ->
            if (_state.value.isPrepared && _state.value.isPlaying) {
                applySpeedInternal(mp, clamped)
            }
        }
        if (_state.value.isActiveSession) notifyService()
    }

    fun setAudiobookPlaybackSpeed(bookId: String, speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        privateStateStore?.setAudiobookPlaybackSpeed(bookId, clamped)
        if (_state.value.activeAudiobookId == bookId) {
            _state.update { it.copy(playbackSpeed = clamped) }
            mediaPlayer?.let { mp ->
                if (_state.value.isPrepared && _state.value.isPlaying) {
                    applySpeedInternal(mp, clamped)
                }
            }
            if (_state.value.isActiveSession) notifyService()
        }
    }

    fun setPodcastPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        podcastPlaybackSpeed = clamped
        privateStateStore?.setPodcastPlaybackSpeed(clamped)
        val curTrack = _state.value.currentTrack
        if (curTrack != null && AudiobookEngineHelpers.extractAudiobookIdFromTrack(curTrack) == null && isTrackPodcast(curTrack)) {
            _state.update { it.copy(playbackSpeed = clamped) }
            mediaPlayer?.let { mp ->
                if (_state.value.isPrepared && _state.value.isPlaying) {
                    applySpeedInternal(mp, clamped)
                }
            }
            if (_state.value.isActiveSession) notifyService()
        }
    }

    // ---- Audiobook Playback Controls (Multi-chapter, Sleep Timer, Volume Boost, Undo Jump) ----

    fun playAudiobook(book: AudiobookEntry, chapterIndex: Int = book.resolvedChapterIndex, seekPositionMs: Long? = null) {
        if (book.chapters.isEmpty()) return
        val safeIdx = chapterIndex.coerceIn(0, book.chapters.lastIndex)
        val isEmbedded = !book.isMultiFileBook && book.chapters.any { it.startOffsetMs > 0L }
        val queueTracks = if (isEmbedded) {
            listOf(AudiobookEngineHelpers.toAudioTrackItem(book, safeIdx))
        } else {
            book.chapters.indices.map { i -> AudiobookEngineHelpers.toAudioTrackItem(book, i) }
        }
        val targetQueueIdx = if (isEmbedded) 0 else safeIdx
        val targetTrack = queueTracks[targetQueueIdx]
        val startPos = seekPositionMs ?: if (isEmbedded) {
            book.chapters[safeIdx].startOffsetMs.takeIf { it > 0L && chapterIndex != book.resolvedChapterIndex }
                ?: book.currentPositionMs
        } else if (chapterIndex == book.resolvedChapterIndex) {
            book.currentPositionMs
        } else {
            0L
        }
        val speed = book.playbackSpeed.coerceIn(0.5f, 2.5f)
        _state.update {
            it.copy(
                queue = queueTracks,
                currentIndex = targetQueueIdx,
                currentTrack = targetTrack,
                activeAudiobookId = book.id,
                activeAudiobookChapterIndex = safeIdx,
                playbackSpeed = speed,
                statusNotice = null,
            )
        }
        loadAndStartTrack(targetTrack, explicitStartPosMs = startPos.coerceAtLeast(0L))
    }

    fun undoAudiobookJump(bookId: String): Boolean {
        val store = privateStateStore ?: return false
        val book = store.getAudiobookById(bookId) ?: return false
        val (target, remaining) = AudiobookEngineHelpers.popLastUndoTarget(book.listeningHistory)
        target ?: return false
        store.updateAudiobook(bookId) { it.copy(listeningHistory = remaining) }
        val isCurrent = _state.value.activeAudiobookId == bookId
        if (isCurrent && target.chapterIndex == _state.value.activeAudiobookChapterIndex && _state.value.isPrepared) {
            val mp = mediaPlayer
            if (mp != null) {
                runCatching { mp.seekTo(target.timestampMs.toInt()) }
                _state.update { it.copy(positionMs = target.timestampMs, statusNotice = "Restored previous spot") }
                store.saveAudiobookProgress(bookId, target.chapterIndex, target.timestampMs)
                return true
            }
        }
        playAudiobook(book.copy(listeningHistory = remaining), chapterIndex = target.chapterIndex, seekPositionMs = target.timestampMs)
        return true
    }

    fun setVolumeBoostEnabled(enabled: Boolean) {
        privateStateStore?.updateAudiobookSettings { it.copy(volumeBoostEnabled = enabled) }
        val mp = mediaPlayer
        val isAbook = _state.value.activeAudiobookId != null
        if (enabled && mp != null && isAbook && _state.value.isPrepared) {
            syncVolumeBoostForCurrentPlayer(mp, isAudiobook = true)
        } else {
            releaseLoudnessEnhancer()
            _state.update { it.copy(volumeBoostActive = false) }
        }
    }

    fun setSleepTimerPreset(preset: SleepTimerPreset) {
        sleepTimerPreset = preset
        cancelSleepTimer(resetPreset = false)
        if (preset == SleepTimerPreset.OFF) {
            sleepTimerDeadlineMs = 0L
            _state.update { it.copy(sleepTimerPreset = SleepTimerPreset.OFF, sleepTimerRemainingMs = 0L) }
            restorePlayerVolumeSafely(mediaPlayer)
            return
        }
        if (preset == SleepTimerPreset.END_OF_CHAPTER) {
            sleepTimerDeadlineMs = 0L
            _state.update { it.copy(sleepTimerPreset = SleepTimerPreset.END_OF_CHAPTER, sleepTimerRemainingMs = 0L) }
            return
        }
        sleepTimerDeadlineMs = System.currentTimeMillis() + preset.durationMs
        _state.update { it.copy(sleepTimerPreset = preset, sleepTimerRemainingMs = preset.durationMs) }
        if (_state.value.isPlaying) {
            startSleepTimerJob()
        }
    }

    private fun startSleepTimerJob() {
        sleepTimerJob?.cancel()
        if (sleepTimerPreset == SleepTimerPreset.OFF || sleepTimerPreset == SleepTimerPreset.END_OF_CHAPTER) return
        if (sleepTimerDeadlineMs <= 0L) {
            sleepTimerDeadlineMs = System.currentTimeMillis() + sleepTimerPreset.durationMs
        }
        sleepTimerJob = scope.launch {
            while (true) {
                val mp = mediaPlayer
                val st = _state.value
                if (mp == null || !st.isPlaying) {
                    restorePlayerVolumeSafely(mp)
                    break
                }
                val remaining = (sleepTimerDeadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
                _state.update { it.copy(sleepTimerRemainingMs = remaining) }
                if (remaining <= 0L) {
                    // Pause, flush checkpoint, and IMMEDIATELY restore volume = 1f so next Play is never muted.
                    sleepTimerPreset = SleepTimerPreset.OFF
                    sleepTimerDeadlineMs = 0L
                    pause()
                    restorePlayerVolumeSafely(mediaPlayer)
                    _state.update {
                        it.copy(
                            sleepTimerPreset = SleepTimerPreset.OFF,
                            sleepTimerRemainingMs = 0L,
                            statusNotice = "Sleep timer paused playback",
                        )
                    }
                    break
                }
                val fadeVol = AudiobookEngineHelpers.computeSleepFadeVolume(remaining)
                runCatching { mp.setVolume(fadeVol, fadeVol) }
                val stepMs = if (remaining <= AudiobookEngineHelpers.SLEEP_FADE_DURATION_MS) 250L else 1_000L
                kotlinx.coroutines.delay(stepMs)
            }
        }
    }

    private fun cancelSleepTimer(resetPreset: Boolean) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restorePlayerVolumeSafely(mediaPlayer)
        if (resetPreset) {
            sleepTimerPreset = SleepTimerPreset.OFF
            sleepTimerDeadlineMs = 0L
            _state.update { it.copy(sleepTimerPreset = SleepTimerPreset.OFF, sleepTimerRemainingMs = 0L) }
        }
    }

    private fun restorePlayerVolumeSafely(mp: MediaPlayer?) {
        if (mp != null) {
            runCatching { mp.setVolume(1.0f, 1.0f) }
        }
    }

    private fun syncVolumeBoostForCurrentPlayer(mp: MediaPlayer, isAudiobook: Boolean) {
        val wantBoost = isAudiobook && (privateStateStore?.libraryPrefs?.value?.audiobookSettings?.volumeBoostEnabled == true)
        if (!wantBoost) {
            releaseLoudnessEnhancer()
            _state.update { it.copy(volumeBoostActive = false) }
            return
        }
        runCatching {
            val sessionId = mp.audioSessionId
            if (sessionId <= 0) {
                releaseLoudnessEnhancer()
                return@runCatching
            }
            val enhancer = loudnessEnhancer ?: LoudnessEnhancer(sessionId).also { loudnessEnhancer = it }
            enhancer.setTargetGain(600) // +6 dB gentle speech clarity boost
            enhancer.enabled = true
            _state.update { it.copy(volumeBoostActive = true) }
        }.onFailure { err ->
            AppLogger.w(TAG, "LoudnessEnhancer unavailable: ${err.message}")
            releaseLoudnessEnhancer()
            _state.update { it.copy(volumeBoostActive = false) }
        }
    }

    private fun releaseLoudnessEnhancer() {
        val old = loudnessEnhancer
        loudnessEnhancer = null
        if (old != null) {
            runCatching { old.enabled = false }
            runCatching { old.release() }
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
        val ids = linkedSetOf<String>().apply {
            trackId?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            packId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                add(it)
                add("pack:$it")
            }
        }
        val uris = linkedSetOf<String>().apply {
            uriString?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        }
        removeTracksByKeys(targetIds = ids, matchKeys = emptySet(), uriStrings = uris)
    }

    /**
     * Removes any queue/currentTrack entry matching [targetIds], [matchKeys], or [uriStrings].
     * If the deleted track was currently loaded or playing, stops cleanly when queue becomes empty
     * or advances to the next remaining item.
     */
    fun removeTracksByKeys(
        targetIds: Set<String>,
        matchKeys: Set<String> = emptySet(),
        uriStrings: Set<String> = emptySet(),
    ) {
        if (targetIds.isEmpty() && matchKeys.isEmpty() && uriStrings.isEmpty()) return
        val cur = _state.value
        if (cur.queue.isEmpty() && cur.currentTrack == null) return
        val normUris = uriStrings.mapNotNull {
            com.subcolab.android.model.CanonicalMediaIdentity.normalizeUriOrPath(it)
        }.toSet()

        fun matches(tr: AudioTrackItem): Boolean {
            if (tr.id in targetIds) return true
            if (!tr.packId.isNullOrBlank() && (tr.packId in targetIds || "pack:${tr.packId}" in targetIds)) return true
            if (tr.uriString in uriStrings) return true
            val trNormUri = com.subcolab.android.model.CanonicalMediaIdentity.normalizeUriOrPath(tr.uriString)
            if (trNormUri != null && trNormUri in normUris) return true
            val trNormPath = com.subcolab.android.model.CanonicalMediaIdentity.normalizeUriOrPath(tr.filePath)
            if (trNormPath != null && trNormPath in normUris) return true
            if (matchKeys.isNotEmpty()) {
                val trKeys = AppPrivateStateStore.buildTrackMatchKeys(tr)
                if (trKeys.any { it in matchKeys }) return true
            }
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
                if (cur.isPlaying) {
                    loadAndStartTrack(nextTr)
                } else {
                    stopTicker()
                    releasePlayer()
                    _state.update {
                        it.copy(positionMs = 0L, durationMs = nextTr.durationMs.coerceAtLeast(0L), isPlaying = false)
                    }
                    notifyService()
                }
            }
        } else if (remaining.size != cur.queue.size) {
            val newIdx = cur.currentTrack?.let { ct -> remaining.indexOfFirst { it.id == ct.id } } ?: -1
            _state.update { it.copy(queue = remaining, currentIndex = newIdx) }
            notifyService()
        }
    }

    fun stopAndClear() {
        persistCurrentPodcastPositionSnapshot()
        cancelSleepTimer(resetPreset = true)
        unregisterBecomingNoisyReceiver()
        stopTicker()
        lyricsLoadJob?.cancel()
        releasePlayer()
        abandonAudioFocus()
        _state.value = MusicPlaybackState(playbackSpeed = musicPlaybackSpeed)
        onMusicSessionStopped?.invoke()
    }

    private fun loadAndStartTrack(track: AudioTrackItem, explicitStartPosMs: Long? = null) {
        cancelSleepTimer(resetPreset = false)
        stopTicker()
        releasePlayer()
        loadLyricsAsync(track.lyricsPath)

        val abookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(track)
        val keys = AppPrivateStateStore.buildTrackMatchKeys(track)
        val isPod = abookId == null && (track.isPodcast || (privateStateStore?.isTrackPodcast(keys) == true))
        if (abookId == null) {
            if (isPod) {
                privateStateStore?.touchPodcastPlayed(keys, track.durationMs)
            } else {
                privateStateStore?.recordTrackPlayed(track)
            }
        }
        val effectiveSpeed = resolveSpeedForTrack(track)

        // Foreground handoff: when a mixed queue reaches a video podcast in foreground, open libmpv
        // while keeping the queue intact and pausing MediaPlayer cleanly so players never overlap.
        if (track.isVideo && !track.packId.isNullOrBlank() && SubcolabApp.isAppInForegroundFlow.value) {
            val handedOff = runCatching { onOpenVideoPodcastTrack?.invoke(track) == true }.getOrDefault(false)
            if (handedOff) {
                unregisterBecomingNoisyReceiver()
                _state.update {
                    it.copy(
                        currentTrack = track,
                        isPrepared = false,
                        isPreparing = false,
                        isPlaying = false,
                        isPaused = true,
                        positionMs = 0L,
                        durationMs = track.durationMs.coerceAtLeast(0L),
                        playbackSpeed = effectiveSpeed,
                        statusNotice = null,
                    )
                }
                notifyService()
                return
            }
        }

        _state.update {
            it.copy(
                currentTrack = track,
                isPrepared = false,
                isPreparing = true,
                isPlaying = false,
                isPaused = false,
                positionMs = 0L,
                durationMs = track.durationMs.coerceAtLeast(0L),
                playbackSpeed = effectiveSpeed,
                statusNotice = null,
            )
        }
        requestAudioFocus()
        registerBecomingNoisyReceiver()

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
            val resumePosMs = explicitStartPosMs ?: resolveInitialPodcastResumeMs(track, durMs)
            val safeStartPos = if (durMs > 0L) resumePosMs.coerceIn(0L, durMs) else resumePosMs.coerceAtLeast(0L)
            runCatching {
                restorePlayerVolumeSafely(player)
                if (safeStartPos > 0L) {
                    player.seekTo(safeStartPos.toInt())
                }
                player.start()
                applySpeedInternal(player, effectiveSpeed)
                syncVolumeBoostForCurrentPlayer(player, isAudiobook = abookId != null)
            }
            lastListenedTickMs = System.currentTimeMillis()
            val curAbookChIdx = if (abookId != null) _state.value.currentIndex else 0
            if (abookId != null) {
                privateStateStore?.saveAudiobookProgress(
                    bookId = abookId,
                    chapterIndex = if (_state.value.queue.size > 1) curAbookChIdx else _state.value.activeAudiobookChapterIndex,
                    positionMs = safeStartPos,
                    durationMs = durMs,
                    completed = false,
                )
            }
            _state.update {
                it.copy(
                    isPrepared = true,
                    isPreparing = false,
                    isPlaying = true,
                    isPaused = false,
                    durationMs = durMs,
                    positionMs = safeStartPos,
                    playbackSpeed = effectiveSpeed,
                    activeAudiobookId = abookId,
                    activeAudiobookChapterIndex = if (abookId != null && it.queue.size > 1) curAbookChIdx else it.activeAudiobookChapterIndex,
                )
            }
            startTicker()
            if (sleepTimerPreset != SleepTimerPreset.OFF && sleepTimerPreset != SleepTimerPreset.END_OF_CHAPTER) {
                startSleepTimerJob()
            }
            notifyService()
        }

        mp.setOnCompletionListener { player ->
            if (mediaPlayer !== player) return@setOnCompletionListener
            val resolvedDur = maxOf(_state.value.durationMs, track.durationMs)
            if (sleepTimerPreset == SleepTimerPreset.END_OF_CHAPTER) {
                cancelSleepTimer(resetPreset = true)
                if (abookId != null) {
                    privateStateStore?.saveAudiobookProgress(
                        bookId = abookId,
                        chapterIndex = _state.value.activeAudiobookChapterIndex,
                        positionMs = resolvedDur,
                        durationMs = resolvedDur,
                    )
                } else {
                    markPodcastCompletedForTrack(track, resolvedDur)
                }
                _state.update { it.copy(isPlaying = false, isPaused = true, positionMs = resolvedDur, statusNotice = "Paused at end of chapter") }
                unregisterBecomingNoisyReceiver()
                stopTicker()
                notifyService()
                return@setOnCompletionListener
            }
            if (abookId != null) {
                val stSnap = _state.value
                val isLastChapter = stSnap.currentIndex >= stSnap.queue.lastIndex
                if (isLastChapter) {
                    privateStateStore?.saveAudiobookProgress(
                        bookId = abookId,
                        chapterIndex = stSnap.activeAudiobookChapterIndex,
                        positionMs = resolvedDur,
                        durationMs = resolvedDur,
                        completed = true,
                    )
                    _state.update { it.copy(isPlaying = false, isPaused = true, positionMs = resolvedDur, statusNotice = "Audiobook completed") }
                    unregisterBecomingNoisyReceiver()
                    stopTicker()
                    notifyService()
                    return@setOnCompletionListener
                } else {
                    next(autoAdvance = true)
                    return@setOnCompletionListener
                }
            }
            markPodcastCompletedForTrack(track, resolvedDur)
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
            unregisterBecomingNoisyReceiver()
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
            var lastSavedAtMs = System.currentTimeMillis()
            while (true) {
                val mp = mediaPlayer
                val stSnapshot = _state.value
                if (mp == null || !stSnapshot.isPrepared || !stSnapshot.isPlaying) {
                    break
                }
                val inFg = SubcolabApp.isAppInForegroundFlow.value
                val lyricsActive = SubcolabApp.isLyricsUiActiveFlow.value
                val overlayVisible = SubcolabApp.isFloatingOverlayVisibleFlow.value
                val curTrack = stSnapshot.currentTrack
                val isPod = curTrack != null && isTrackPodcast(curTrack)
                val now = System.currentTimeMillis()

                val needPositionUi = inFg || overlayVisible
                val needCheckpoint = isPod && (now - lastSavedAtMs >= PODCAST_CHECKPOINT_INTERVAL_MS)

                if (needPositionUi || needCheckpoint) {
                    val pos = runCatching { mp.currentPosition.toLong() }.getOrNull()
                    val dur = runCatching { mp.duration.toLong() }.getOrNull()
                    if (pos != null) {
                        val safePos = pos.coerceAtLeast(0L)
                        val resolvedDur = dur?.takeIf { it > 0L } ?: stSnapshot.durationMs
                        if (needPositionUi) {
                            _state.update { st ->
                                st.copy(
                                    positionMs = safePos,
                                    durationMs = resolvedDur,
                                )
                            }
                        }
                        if (needCheckpoint) {
                            lastSavedAtMs = now
                            savePodcastResumeForTrack(curTrack, safePos, resolvedDur)
                        }
                    }
                }

                val delayMs = when {
                    inFg && lyricsActive -> TICK_LYRICS_FG_MS
                    inFg || overlayVisible -> TICK_ACTIVE_UI_MS
                    isPod -> (PODCAST_CHECKPOINT_INTERVAL_MS - (System.currentTimeMillis() - lastSavedAtMs))
                        .coerceIn(TICK_ACTIVE_UI_MS, PODCAST_CHECKPOINT_INTERVAL_MS)
                    else -> TICK_IDLE_BG_MS
                }
                withTimeoutOrNull(delayMs) {
                    tickerWakeChannel.receive()
                }
            }
        }
    }

    private fun isTrackPodcast(track: AudioTrackItem): Boolean {
        if (track.isPodcast) return true
        val store = privateStateStore ?: return false
        return store.isTrackPodcast(AppPrivateStateStore.buildTrackMatchKeys(track))
    }

    private fun resolveSpeedForTrack(track: AudioTrackItem?): Float {
        val abookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(track)
        if (abookId != null) {
            return privateStateStore?.getAudiobookById(abookId)?.playbackSpeed?.coerceIn(0.5f, 2.5f) ?: 1.0f
        }
        return if (track != null && isTrackPodcast(track)) {
            podcastPlaybackSpeed
        } else {
            musicPlaybackSpeed
        }
    }

    private fun resolveInitialPodcastResumeMs(track: AudioTrackItem, preparedDurationMs: Long): Long {
        if (settingsRepo?.settings?.value?.podcastAutoResumeEnabled == false) return 0L
        val store = privateStateStore ?: return 0L
        val keys = AppPrivateStateStore.buildTrackMatchKeys(track)
        val isPod = track.isPodcast || store.isTrackPodcast(keys)
        if (!isPod) return 0L
        val saved = store.getPodcastResume(keys) ?: return 0L
        if (saved.completed) return 0L
        val effectiveDur = maxOf(preparedDurationMs, saved.durationMs, track.durationMs)
        val validPos = AppPrivateStateStore.resolveValidResumePositionMs(saved.positionMs, effectiveDur)
        return if (validPos > 0L) (validPos - PODCAST_AUTO_REWIND_MS).coerceAtLeast(0L) else 0L
    }

    private fun persistCurrentPodcastPositionSnapshot() {
        val st = _state.value
        val track = st.currentTrack ?: return
        if (!st.isPrepared) return
        val livePos = mediaPlayer?.let { runCatching { it.currentPosition.toLong() }.getOrNull() } ?: st.positionMs
        savePodcastResumeForTrack(track, livePos, st.durationMs)
    }

    private fun savePodcastResumeForTrack(track: AudioTrackItem?, positionMs: Long, durationMs: Long) {
        val store = privateStateStore ?: return
        if (track == null) return
        val abookId = AudiobookEngineHelpers.extractAudiobookIdFromTrack(track)
        if (abookId != null) {
            val now = System.currentTimeMillis()
            val delta = if (lastListenedTickMs > 0L && _state.value.isPlaying) {
                (now - lastListenedTickMs).coerceIn(0L, 60_000L)
            } else {
                0L
            }
            lastListenedTickMs = now
            store.saveAudiobookProgress(
                bookId = abookId,
                chapterIndex = _state.value.activeAudiobookChapterIndex,
                positionMs = positionMs,
                durationMs = durationMs,
                listenedDeltaMs = delta,
            )
            return
        }
        if (settingsRepo?.settings?.value?.podcastAutoResumeEnabled == false) return
        val keys = AppPrivateStateStore.buildTrackMatchKeys(track)
        if (track.isPodcast || store.isTrackPodcast(keys)) {
            store.savePodcastResume(keys, positionMs, durationMs)
        }
    }

    private fun markPodcastCompletedForTrack(track: AudioTrackItem?, durationMs: Long) {
        if (settingsRepo?.settings?.value?.podcastAutoResumeEnabled == false) return
        val store = privateStateStore ?: return
        if (track == null) return
        val keys = AppPrivateStateStore.buildTrackMatchKeys(track)
        if (track.isPodcast || store.isTrackPodcast(keys)) {
            store.markPodcastCompleted(keys, durationMs)
        }
    }

    private fun registerBecomingNoisyReceiver() {
        if (isNoisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            isNoisyReceiverRegistered = true
        }
    }

    private fun unregisterBecomingNoisyReceiver() {
        if (!isNoisyReceiverRegistered) return
        runCatching {
            appContext.unregisterReceiver(becomingNoisyReceiver)
        }
        isNoisyReceiverRegistered = false
    }

    private fun stopTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun releasePlayer() {
        releaseLoudnessEnhancer()
        val old = mediaPlayer
        mediaPlayer = null
        if (old != null) {
            runCatching { old.setVolume(1.0f, 1.0f) }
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
