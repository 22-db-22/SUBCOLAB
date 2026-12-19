package com.subcolab.android.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Surface
import com.subcolab.android.model.VideoChunkInfo
import com.subcolab.android.util.AppLogger
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PlayerUiState(
    val isInitialized: Boolean = false,
    val isFileLoaded: Boolean = false,
    val isPaused: Boolean = false,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val subtitlesEnabled: Boolean = true,
    val hasSubtitleTrack: Boolean = false,
    val hasOrigSubtitleTrack: Boolean = false,
    val activeSubtitleTrack: String = "en", // "en" | "orig" | "off"
    val origLangCode: String? = null,
    val bufferingMessage: String? = null,
    val error: String? = null,
)

/**
 * Pure JVM-testable codec profile selector & log/stream heuristics for libmpv.
 * Keeps `mediacodec-copy` as default for clean MP4/MKV streams and falls back to
 * software FFmpeg (`hwdec=no`) on MPEG-TS, unsupported legacy/10-bit/interlaced codecs,
 * or runtime MediaCodec/surface decoder failures.
 */
object MpvCodecProfile {
    enum class VideoDecodeProfile {
        HARDWARE_COPY,
        SOFTWARE_FFMPEG,
    }

    private const val TS_SYNC_BYTE: Byte = 0x47
    private const val TS_PACKET_SIZE = 188

    private val SOFTWARE_FIRST_EXTENSIONS = setOf(
        "ts", "m2ts", "mts", "flv", "avi", "wmv", "vob", "mpg", "mpeg", "rmvb", "divx",
    )

    private val LEGACY_VIDEO_CODECS = setOf(
        "mpeg2video", "mpeg1video", "msmpeg4", "msmpeg4v3", "wmv1", "wmv2", "wmv3",
        "vc1", "flv1", "vp6", "vp6f", "rv40", "theora",
    )

    fun buildDemuxerLavfOptions(): String = "fflags=+genpts+discardcorrupt"

    /**
     * Detects raw MPEG-TS container sync bytes (0x47 every 188 bytes) even when the file
     * has no extension (e.g., Vaulted videos) or carries a misleading `.mp4` extension.
     */
    fun isMpegTsSyncBytes(bytes: ByteArray?, length: Int = bytes?.size ?: 0): Boolean {
        if (bytes == null || length <= TS_PACKET_SIZE) return false
        val safeLen = length.coerceAtMost(bytes.size)
        if (safeLen <= TS_PACKET_SIZE) return false

        val maxStart = minOf(TS_PACKET_SIZE, safeLen - TS_PACKET_SIZE)
        for (start in 0 until maxStart) {
            if (bytes[start] == TS_SYNC_BYTE && bytes[start + TS_PACKET_SIZE] == TS_SYNC_BYTE) {
                val thirdOffset = start + TS_PACKET_SIZE * 2
                if (thirdOffset < safeLen) {
                    if (bytes[thirdOffset] == TS_SYNC_BYTE) return true
                } else if (start == 0) {
                    return true
                }
            }
        }
        return false
    }

    fun detectProactiveProfile(
        sourcePath: String,
        headerBytes: ByteArray? = null,
        vcodecHint: String? = null,
        pixFmtHint: String? = null,
        interlaced: Boolean = false,
    ): VideoDecodeProfile {
        if (isMpegTsSyncBytes(headerBytes)) {
            return VideoDecodeProfile.SOFTWARE_FFMPEG
        }
        if (interlaced) {
            return VideoDecodeProfile.SOFTWARE_FFMPEG
        }

        val cleanPath = sourcePath.substringBefore('?').substringBefore('#')
        val ext = cleanPath.substringAfterLast('.', "").lowercase()
        if (ext in SOFTWARE_FIRST_EXTENSIONS) {
            return VideoDecodeProfile.SOFTWARE_FFMPEG
        }

        val codec = vcodecHint?.trim()?.lowercase().orEmpty()
        val pixFmt = pixFmtHint?.trim()?.lowercase().orEmpty()
        if (codec in LEGACY_VIDEO_CODECS) {
            return VideoDecodeProfile.SOFTWARE_FFMPEG
        }
        if ((codec.contains("h264") || codec.contains("avc") || codec.isEmpty()) &&
            (pixFmt.contains("10le") || pixFmt.contains("10be") || pixFmt.contains("p010") ||
                pixFmt.contains("high10") || pixFmt.contains("hi10") || pixFmt.contains("yuv422") ||
                pixFmt.contains("yuv444"))
        ) {
            return VideoDecodeProfile.SOFTWARE_FFMPEG
        }

        return VideoDecodeProfile.HARDWARE_COPY
    }

    fun shouldFallbackToSoftwareOnLog(prefix: String, message: String): Boolean {
        val p = prefix.lowercase()
        val m = message.lowercase()
        if ((p.contains("mediacodec") || m.contains("mediacodec")) &&
            (m.contains("null") || m.contains("failed") || m.contains("error") ||
                m.contains("configure") || m.contains("unsupported") || m.contains("exception"))
        ) {
            return true
        }
        if (m.contains("both surface and native_window are null")) {
            return true
        }
        if (p.contains("hwdec") &&
            (m.contains("fail") || m.contains("error") || m.contains("could not") || m.contains("not available"))
        ) {
            return true
        }
        if (p.contains("ffmpeg/video") &&
            (m.contains("could not open codec") || m.contains("hwaccel") || m.contains("failed to initialise"))
        ) {
            return true
        }
        return false
    }

    fun isGpuSurfaceFaultOnLog(prefix: String, message: String): Boolean {
        return (prefix.contains("vo/gpu", ignoreCase = true) && message.contains("OUT_OF_MEMORY", ignoreCase = true)) ||
            (prefix.contains("vo/gpu", ignoreCase = true) && message.contains("OpenGL error", ignoreCase = true)) ||
            (prefix.contains("mediacodec", ignoreCase = true) && message.contains("NULL", ignoreCase = true)) ||
            (prefix.contains("ffmpeg/video", ignoreCase = true) && message.contains("Both surface and native_window are NULL", ignoreCase = true))
    }

    /**
     * Never enable `mediacodec-copy` before a valid Android Surface is attached;
     * otherwise FFmpeg emits `Both surface and native_window are NULL`.
     */
    fun resolveHwdecOption(
        profile: VideoDecodeProfile,
        hasValidSurface: Boolean,
    ): String {
        return if (profile == VideoDecodeProfile.HARDWARE_COPY && hasValidSurface) {
            "mediacodec-copy"
        } else {
            "no"
        }
    }
}

class MpvPlayerController(private val context: Context) {

    companion object {
        private const val TAG = "MpvPlayerController"
        private const val MPV_FORMAT_FLAG = 3
        private const val MPV_FORMAT_INT64 = 4
        private const val MPV_FORMAT_DOUBLE = 5
        private const val MPV_EVENT_START_FILE = 6
        private const val MPV_EVENT_END_FILE = 7
        private const val MPV_EVENT_FILE_LOADED = 8
        private const val SOFTWARE_FALLBACK_DROP_THRESHOLD = 18L

        private val mpvLock = Any()

        @Volatile
        private var activeController: MpvPlayerController? = null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isCreated = false
    @Volatile
    private var isSurfaceAttached = false
    @Volatile
    private var isFileLoaded = false
    @Volatile
    private var loadRequested = false
    @Volatile
    private var hwdecNoRetried = false
    @Volatile
    private var awaitingStartFile = false
    @Volatile
    private var currentDecodeProfile = MpvCodecProfile.VideoDecodeProfile.HARDWARE_COPY

    private var activePfd: ParcelFileDescriptor? = null
    private var loadedVideoSource: String? = null
    private var loadedPlaybackTarget: String? = null
    private var pendingLoadVideo: String? = null

    private var currentSubLoadedPath: String? = null
    private var pendingEnSrtPath: String? = null
    private var pendingEnCueCount: Int = 0
    private var pendingOrigSrtPath: String? = null
    private var pendingOrigCueCount: Int = 0
    private var desiredSubMode: String = "en" // "en" | "orig" | "off"
    private var userSubDelaySec: Double = 0.0
    private var subFontSize: Int = 46
    private var subBorderSize: Int = 3
    private var subBoxEnabled: Boolean = false

    // Chunked & live streaming state
    private var chunkList: List<VideoChunkInfo> = emptyList()
    private var currentChunkIndex: Int = -1
    private var totalDurationHintSec: Double = 0.0
    private var stitchedVideoSource: String? = null
    private var liveAudioSource: String? = null
    private var attachedAudioSource: String? = null
    private var allChunksDownloaded: Boolean = false
    private var isPlayingStitched: Boolean = false
    private var waitingForNextChunkIndex: Int? = null
    private var pendingSeekInChunkSec: Double? = null
    private var eofHandledForCurrentChunk: Boolean = false

    @Volatile
    private var lastMpvErrorLog: String? = null
    @Volatile
    private var gpuFallbackTriggered = false
    @Volatile
    private var attachedSurfaceRef: Surface? = null

    private var pendingSurface: Surface? = null
    private var pendingSurfaceWidth: Int = 0
    private var pendingSurfaceHeight: Int = 0

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val logObserver = object : MPVLib.LogObserver {
        override fun logMessage(prefix: String, level: Int, text: String) {
            val clean = text.trim()
            if (clean.isEmpty()) return
            if (level <= 20) {
                if (loadRequested) {
                    lastMpvErrorLog = "[$prefix] $clean"
                }
                AppLogger.e(TAG, "mpv[$prefix]: $clean")

                if (MpvCodecProfile.shouldFallbackToSoftwareOnLog(prefix, clean) && !hwdecNoRetried) {
                    mainHandler.post { switchToSoftwareDecodeSafely(reason = "[$prefix] $clean") }
                }

                // Self-heal black screen caused by Mali/Samsung OpenGL texture OUT_OF_MEMORY
                // or Android 17 MediaCodec NULL surface errors during playback or rotation.
                if (MpvCodecProfile.isGpuSurfaceFaultOnLog(prefix, clean) && !gpuFallbackTriggered) {
                    gpuFallbackTriggered = true
                    mainHandler.post { recoverVideoOutputSafely(reason = "[$prefix] $clean") }
                }
            } else if (level <= 30) {
                AppLogger.w(TAG, "mpv[$prefix]: $clean")
                if (MpvCodecProfile.shouldFallbackToSoftwareOnLog(prefix, clean) && !hwdecNoRetried) {
                    mainHandler.post { switchToSoftwareDecodeSafely(reason = "[$prefix] $clean") }
                }
            }
        }
    }

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String) = Unit

        override fun eventProperty(property: String, value: Long) {
            if (property == "decoder-frame-drop-count" &&
                value >= SOFTWARE_FALLBACK_DROP_THRESHOLD &&
                isFileLoaded &&
                !hwdecNoRetried &&
                currentDecodeProfile == MpvCodecProfile.VideoDecodeProfile.HARDWARE_COPY
            ) {
                mainHandler.post {
                    switchToSoftwareDecodeSafely(reason = "decoder-frame-drop-count=$value")
                }
            }
        }

        override fun eventProperty(property: String, value: Double) {
            mainHandler.post {
                if (!isCreated || activeController !== this@MpvPlayerController) return@post
                when (property) {
                    "time-pos" -> {
                        val globalPos = if (currentChunkIndex >= 0 && !isPlayingStitched) {
                            val chunkOffset = chunkList.getOrNull(currentChunkIndex)?.startSec ?: 0.0
                            chunkOffset + value
                        } else {
                            value
                        }
                        _uiState.update { it.copy(positionSec = globalPos) }
                    }
                    "duration" -> {
                        val effectiveDuration = if (currentChunkIndex >= 0 && !isPlayingStitched) {
                            val chunkEnd = (chunkList.getOrNull(currentChunkIndex)?.startSec ?: 0.0) + value
                            maxOf(totalDurationHintSec, chunkList.lastOrNull()?.endSec ?: 0.0, chunkEnd)
                        } else {
                            value
                        }
                        _uiState.update { it.copy(durationSec = effectiveDuration) }
                    }
                }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            mainHandler.post {
                if (!isCreated || activeController !== this@MpvPlayerController) return@post
                when (property) {
                    "pause" -> _uiState.update { it.copy(isPaused = value) }
                    "eof-reached" -> {
                        if (value && isFileLoaded && currentChunkIndex >= 0 && !isPlayingStitched && !eofHandledForCurrentChunk) {
                            eofHandledForCurrentChunk = true
                            handleChunkEndReached()
                        }
                    }
                }
            }
        }

        override fun eventProperty(property: String, value: String) = Unit

        override fun event(eventId: Int) {
            when (eventId) {
                MPV_EVENT_START_FILE -> {
                    mainHandler.post {
                        if (!isCreated || activeController !== this@MpvPlayerController) return@post
                        awaitingStartFile = false
                        AppLogger.i(TAG, "MPV_EVENT_START_FILE received")
                    }
                }
                MPV_EVENT_FILE_LOADED -> {
                    mainHandler.post {
                        if (!isCreated || activeController !== this@MpvPlayerController) return@post
                        awaitingStartFile = false
                        AppLogger.i(TAG, "MPV_EVENT_FILE_LOADED received (chunkIdx=$currentChunkIndex, profile=$currentDecodeProfile)")
                        isFileLoaded = true
                        eofHandledForCurrentChunk = false
                        applyEffectiveSubDelayLocked()
                        applySubtitleAppearanceLocked()
                        if (currentChunkIndex >= 0 && !isPlayingStitched) {
                            pendingSeekInChunkSec?.let { targetSec ->
                                pendingSeekInChunkSec = null
                                runCatching {
                                    MPVLib.command(arrayOf("seek", targetSec.toString(), "absolute"))
                                }
                            }
                        } else {
                            val extAudio = liveAudioSource
                            if (!extAudio.isNullOrBlank() && attachedAudioSource != extAudio) {
                                runCatching {
                                    MPVLib.command(arrayOf("audio-add", extAudio, "select"))
                                    attachedAudioSource = extAudio
                                    AppLogger.i(TAG, "Attached separate live DASH audio stream")
                                }.onFailure { err ->
                                    AppLogger.w(TAG, "audio-add failed for live stream", err)
                                }
                            }
                        }
                        _uiState.update { it.copy(isFileLoaded = true, bufferingMessage = null, error = null) }
                        applyPendingSubtitlesInternal()
                    }
                }
                MPV_EVENT_END_FILE -> {
                    mainHandler.post {
                        if (!isCreated || activeController !== this@MpvPlayerController) return@post
                        if (awaitingStartFile) {
                            AppLogger.d(TAG, "Ignoring MPV_EVENT_END_FILE from previous chunk during loadfile transition")
                            return@post
                        }
                        val wasLoaded = isFileLoaded
                        val hadRequested = loadRequested
                        val errSnapshot = lastMpvErrorLog
                        AppLogger.i(
                            TAG,
                            "MPV_EVENT_END_FILE received (wasLoaded=$wasLoaded, requested=$hadRequested, chunkIdx=$currentChunkIndex, hwdecRetried=$hwdecNoRetried, err=$errSnapshot)",
                        )
                        if (wasLoaded && currentChunkIndex >= 0 && !isPlayingStitched && !eofHandledForCurrentChunk) {
                            eofHandledForCurrentChunk = true
                            handleChunkEndReached()
                            return@post
                        }
                        if (hadRequested && !wasLoaded) {
                            val currentPlaybackTarget = loadedPlaybackTarget
                            if (!hwdecNoRetried && !currentPlaybackTarget.isNullOrBlank()) {
                                hwdecNoRetried = true
                                AppLogger.w(TAG, "Retrying local loadfile once with hwdec=no software fallback...")
                                runCatching {
                                    applyDecodeProfileLocked(MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG)
                                    MPVLib.command(arrayOf("loadfile", currentPlaybackTarget))
                                    MPVLib.setPropertyBoolean("pause", false)
                                }.onFailure { retryErr ->
                                    _uiState.update {
                                        it.copy(
                                            isFileLoaded = false,
                                            error = "Playback failed: ${errSnapshot ?: retryErr.message ?: "unknown"}",
                                        )
                                    }
                                }
                            } else {
                                _uiState.update {
                                    it.copy(
                                        isFileLoaded = false,
                                        error = errSnapshot
                                            ?: "Could not open video file in libmpv (MPV_EVENT_END_FILE).",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun handleChunkEndReached() {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this || currentChunkIndex < 0 || isPlayingStitched) return
            val nextIdx = currentChunkIndex + 1
            if (nextIdx < chunkList.size) {
                AppLogger.i(TAG, "Advancing seamlessly to video chunk ${nextIdx + 1}/${chunkList.size}")
                loadChunkLocked(nextIdx, seekLocalSec = 0.0)
            } else if (!allChunksDownloaded && stitchedVideoSource == null) {
                waitingForNextChunkIndex = nextIdx
                _uiState.update {
                    it.copy(bufferingMessage = "Buffering chunk ${nextIdx + 1}...")
                }
                AppLogger.i(TAG, "Waiting for chunk ${nextIdx + 1} to finish downloading...")
            } else {
                waitingForNextChunkIndex = null
                _uiState.update { it.copy(bufferingMessage = null) }
            }
        }
    }

    fun initializeIfNeeded(
        subtitleFontSize: Int = 46,
        subtitleDelaySec: Float = 0f,
        subtitleBorderSize: Int = 3,
        subtitleBoxEnabled: Boolean = false,
    ) {
        synchronized(mpvLock) {
            subFontSize = subtitleFontSize.coerceIn(28, 72)
            userSubDelaySec = subtitleDelaySec.toDouble().coerceIn(-15.0, 15.0)
            subBorderSize = subtitleBorderSize.coerceIn(0, 6)
            subBoxEnabled = subtitleBoxEnabled

            if (isCreated && activeController === this) {
                applyEffectiveSubDelayLocked()
                applySubtitleAppearanceLocked()
                return
            }
            activeController?.let { prior ->
                if (prior !== this) {
                    AppLogger.w(TAG, "Releasing prior active MpvPlayerController before init")
                    prior.releaseInternalLocked()
                }
            }

            val fontsDir = prepareMpvFontsDir()
            val primaryOk = tryInitMpv(
                fontsDir = fontsDir,
                hwdecMode = "no",
            )
            if (!primaryOk) {
                AppLogger.w(TAG, "Retrying libmpv init with safe software fallback")
                runCatching { MPVLib.destroy() }
                val fallbackOk = tryInitMpv(
                    fontsDir = fontsDir,
                    hwdecMode = "no",
                )
                if (!fallbackOk) {
                    return
                }
            }

            isCreated = true
            activeController = this
            _uiState.update { it.copy(isInitialized = true, error = null) }
            AppLogger.i(TAG, "libmpv initialized successfully (fontDir=${fontsDir.absolutePath})")

            val surf = pendingSurface
            if (surf != null && surf.isValid) {
                attachSurfaceInternalLocked(surf, pendingSurfaceWidth, pendingSurfaceHeight)
            }
        }
    }

    private fun tryInitMpv(
        fontsDir: File,
        hwdecMode: String,
    ): Boolean {
        return try {
            MPVLib.create(context.applicationContext)
            // Keep vo=null until an Android Surface is attached (prevents MediaCodec NULL surface
            // and EGL/GL texture OUT_OF_MEMORY before the SurfaceView window is ready).
            setOpt("vo", "null")
            setOpt("force-window", "no")
            setOpt("gpu-context", "android")
            setOpt("gpu-api", "opengl")
            setOpt("opengl-es", "yes")
            // Defer hardware MediaCodec activation until attachSurfaceInternalLocked provides a valid Surface
            // to prevent `mediacodec: Both surface and native_window are NULL`.
            setOpt("hwdec", "no")
            setOpt("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
            // Keep OpenGL texture memory minimal to prevent Mali/Samsung OUT_OF_MEMORY on rotation
            setOpt("vd-lavc-dr", "no")
            setOpt("opengl-pbo", "no")
            // Clean scrubbing & resilient demuxing for damaged/TS/concatenated containers
            setOpt("hr-seek", "yes")
            setOpt("hr-seek-framedrop", "no")
            setOpt("demuxer-lavf-o", MpvCodecProfile.buildDemuxerLavfOptions())
            setOpt("vd-lavc-o", "err_detect=ignore_err")
            setOpt("ad-lavc-o", "err_detect=ignore_err")
            setOpt("scale", "spline36")
            setOpt("cscale", "spline36")
            setOpt("dscale", "mitchell")
            setOpt("sws-fast", "no")
            setOpt("ao", "audiotrack,opensles")
            setOpt("audio-buffer", "0.4")
            setOpt("ytdl", "no")
            setOpt("keep-open", "yes")
            setOpt("cache", "yes")
            setOpt("cache-pause-wait", "1")
            setOpt("demuxer-max-bytes", "64MiB")
            setOpt("demuxer-max-back-bytes", "24MiB")
            setOpt("demuxer-readahead-secs", "30")
            setOpt("gapless-audio", "yes")
            setOpt("prefetch-playlist", "yes")
            setOpt("sub-auto", "no")
            setOpt("sub-fix-timing", "yes")

            // Point ONLY to private single-font directory so libass/fontconfig NEVER scans /system/fonts
            setOpt("config-dir", fontsDir.absolutePath)
            setOpt("sub-fonts-dir", fontsDir.absolutePath)
            setOpt("sub-font", "Roboto")
            setOpt("sub-font-provider", "none")

            // Crisp yellow subtitles with live-configurable border & optional box
            setOpt("sub-color", "#FFFF00")
            setOpt("sub-border-color", "#000000")
            setOpt("sub-border-size", subBorderSize.coerceIn(0, 6).toString())
            setOpt("sub-shadow-color", "#80000000")
            setOpt("sub-shadow-offset", if (subBoxEnabled) "0" else "1")
            setOpt("sub-border-style", if (subBoxEnabled) "background-box" else "outline-and-shadow")
            setOpt("sub-back-color", if (subBoxEnabled) "#99000000" else "#00000000")
            setOpt("sub-font-size", subFontSize.coerceIn(28, 72).toString())
            setOpt("sub-margin-y", "36")

            MPVLib.init()
            runCatching { MPVLib.addLogObserver(logObserver) }
            MPVLib.addObserver(observer)
            MPVLib.observeProperty("time-pos", MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("duration", MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("pause", MPV_FORMAT_FLAG)
            MPVLib.observeProperty("eof-reached", MPV_FORMAT_FLAG)
            MPVLib.observeProperty("decoder-frame-drop-count", MPV_FORMAT_INT64)
            true
        } catch (t: Throwable) {
            AppLogger.e(TAG, "libmpv init failed (hwdec=$hwdecMode)", t)
            _uiState.update { it.copy(error = t.message ?: "libmpv init failed ($hwdecMode)") }
            false
        }
    }

    private fun applyDecodeProfileLocked(profile: MpvCodecProfile.VideoDecodeProfile) {
        currentDecodeProfile = profile
        val hasValidSurface = isSurfaceAttached && (attachedSurfaceRef?.isValid == true || pendingSurface?.isValid == true)
        val hwdecVal = MpvCodecProfile.resolveHwdecOption(profile, hasValidSurface)
        runCatching {
            when {
                hwdecVal == "no" -> {
                    MPVLib.setPropertyString("hwdec", "no")
                    MPVLib.setPropertyString("vd-lavc-threads", "4")
                    MPVLib.setPropertyString("vd-lavc-fast", "no")
                }
                else -> {
                    MPVLib.setPropertyString("hwdec", hwdecVal)
                    MPVLib.setPropertyString("vd-lavc-threads", "0")
                    MPVLib.setPropertyString("vd-lavc-fast", "yes")
                }
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "applyDecodeProfileLocked($profile, hwdec=$hwdecVal) failed", err)
        }
    }

    private fun switchToSoftwareDecodeSafely(reason: String) {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this || hwdecNoRetried) return
            hwdecNoRetried = true
            AppLogger.w(TAG, "Switching dynamically to software FFmpeg decoding (hwdec=no): $reason")
            applyDecodeProfileLocked(MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG)
            if (isFileLoaded) {
                runCatching {
                    MPVLib.command(arrayOf("seek", "0", "relative+exact"))
                }
            }
        }
    }

    private fun peekHeaderBytes(videoSource: String): ByteArray? {
        if (videoSource.startsWith("http://", ignoreCase = true) ||
            videoSource.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        return runCatching {
            val buf = ByteArray(512)
            val stream = when {
                videoSource.startsWith("content://", ignoreCase = true) -> {
                    context.contentResolver.openInputStream(Uri.parse(videoSource))
                }
                videoSource.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(videoSource).path ?: return@runCatching null
                    File(path).takeIf { it.exists() && it.isFile }?.inputStream()
                }
                else -> {
                    File(videoSource).takeIf { it.exists() && it.isFile }?.inputStream()
                }
            } ?: return@runCatching null
            stream.use { input ->
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                if (total > 0) buf.copyOf(total) else null
            }
        }.getOrNull()
    }

    private fun recoverVideoOutputSafely(reason: String) {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this) return
            AppLogger.w(TAG, "Triggering safe video output recovery after: $reason")
            runCatching {
                if (!hwdecNoRetried && MpvCodecProfile.shouldFallbackToSoftwareOnLog("", reason)) {
                    hwdecNoRetried = true
                    applyDecodeProfileLocked(MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG)
                }
                val surf = pendingSurface
                if (isSurfaceAttached && surf != null && surf.isValid) {
                    MPVLib.setPropertyString("vo", "null")
                    if (pendingSurfaceWidth > 0 && pendingSurfaceHeight > 0) {
                        MPVLib.setPropertyString("android-surface-size", "${pendingSurfaceWidth}x${pendingSurfaceHeight}")
                    }
                    MPVLib.setPropertyString("vo", "gpu")
                    if (isFileLoaded) {
                        MPVLib.command(arrayOf("seek", "0", "relative+exact"))
                    }
                }
            }.onFailure { err ->
                AppLogger.w(TAG, "Video output recovery failed", err)
            }
        }
    }

    private fun setOpt(name: String, value: String) {
        runCatching {
            MPVLib.setOptionString(name, value)
        }.onFailure { err ->
            AppLogger.w(TAG, "setOptionString($name=$value) failed", err)
        }
    }

    private fun prepareMpvFontsDir(): File {
        val fontsDir = File(context.filesDir, "mpv_fonts").apply { mkdirs() }
        val targetRoboto = File(fontsDir, "Roboto-Regular.ttf")
        val targetSubfont = File(fontsDir, "subfont.ttf")

        if (targetRoboto.exists() && targetRoboto.length() > 0L &&
            targetSubfont.exists() && targetSubfont.length() > 0L
        ) {
            return fontsDir
        }

        val candidates = listOf(
            File("/system/fonts/Roboto-Regular.ttf"),
            File("/system/fonts/DroidSans.ttf"),
            File("/system/fonts/NotoSans-Regular.ttf"),
        )
        val sourceFont = candidates.firstOrNull { it.exists() && it.isFile && it.length() > 0L }
        if (sourceFont != null) {
            runCatching {
                if (!targetRoboto.exists() || targetRoboto.length() == 0L) {
                    sourceFont.copyTo(targetRoboto, overwrite = true)
                }
                if (!targetSubfont.exists() || targetSubfont.length() == 0L) {
                    sourceFont.copyTo(targetSubfont, overwrite = true)
                }
                AppLogger.i(TAG, "Prepared private mpv font from ${sourceFont.name} (${sourceFont.length()} bytes)")
            }.onFailure { err ->
                AppLogger.e(TAG, "Failed to copy single font ${sourceFont.absolutePath}", err)
            }
        } else {
            AppLogger.w(TAG, "No Roboto-Regular.ttf or DroidSans.ttf found in /system/fonts")
        }
        return fontsDir
    }

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        synchronized(mpvLock) {
            pendingSurface = surface
            pendingSurfaceWidth = width
            pendingSurfaceHeight = height
            if (!isCreated || activeController !== this) {
                AppLogger.d(TAG, "attachSurface deferred until libmpv init completes (${width}x${height})")
                return
            }
            attachSurfaceInternalLocked(surface, width, height)
        }
    }

    private fun attachSurfaceInternalLocked(surface: Surface, width: Int, height: Int) {
        if (!isCreated || activeController !== this) return
        if (!surface.isValid) {
            AppLogger.w(TAG, "attachSurface skipped: Surface is invalid")
            return
        }
        // Avoid redundant attachSurface calls for the exact same Surface instance
        if (isSurfaceAttached && attachedSurfaceRef === surface) {
            if (width > 0 && height > 0) {
                runMpvSafe("updateSurfaceSize(${width}x${height})") {
                    MPVLib.setPropertyString("android-surface-size", "${width}x${height}")
                }
            }
            flushPendingLoadLocked()
            return
        }
        runMpvSafe("attachSurface") {
            val wasLoadedBeforeAttach = isFileLoaded
            MPVLib.attachSurface(surface)
            if (width > 0 && height > 0) {
                MPVLib.setPropertyString("android-surface-size", "${width}x${height}")
            }
            // Activate GPU video output only AFTER a valid Surface is attached
            MPVLib.setPropertyString("force-window", "yes")
            MPVLib.setPropertyString("vo", "gpu")
            attachedSurfaceRef = surface
            isSurfaceAttached = true
            if (currentDecodeProfile == MpvCodecProfile.VideoDecodeProfile.HARDWARE_COPY && !hwdecNoRetried) {
                applyDecodeProfileLocked(MpvCodecProfile.VideoDecodeProfile.HARDWARE_COPY)
            }
            AppLogger.i(TAG, "Surface attached (${width}x${height}, vo=gpu, hwdec=${MpvCodecProfile.resolveHwdecOption(currentDecodeProfile, hasValidSurface = !hwdecNoRetried)})")
            if (wasLoadedBeforeAttach) {
                // Force immediate frame redraw after rotation / PiP return so screen never stays black
                runCatching { MPVLib.command(arrayOf("seek", "0", "relative+exact")) }
            }
            flushPendingLoadLocked()
        }
    }

    fun updateSurfaceSize(width: Int, height: Int) {
        synchronized(mpvLock) {
            pendingSurfaceWidth = width
            pendingSurfaceHeight = height
            if (!isCreated || activeController !== this || !isSurfaceAttached || width <= 0 || height <= 0) return
            runMpvSafe("updateSurfaceSize(${width}x${height})") {
                MPVLib.setPropertyString("android-surface-size", "${width}x${height}")
            }
        }
    }

    fun detachSurface() {
        synchronized(mpvLock) {
            pendingSurface = null
            attachedSurfaceRef = null
            isSurfaceAttached = false
            if (!isCreated || activeController !== this) return
            runMpvSafe("detachSurface") {
                // CRITICAL: Drop hardware decoder & GPU VO BEFORE detaching Android Surface so
                // MediaCodec never sees a NULL surface and EGL textures tear down cleanly.
                runCatching { MPVLib.setPropertyString("hwdec", "no") }
                runCatching { MPVLib.setPropertyString("vo", "null") }
                runCatching { MPVLib.setPropertyString("force-window", "no") }
                MPVLib.detachSurface()
            }
        }
    }

    /**
     * Coordinates full-file playback (local/stitched/cached), smooth live HTTP/HLS streaming
     * (with optional separate DASH audio stream), and fallback chunk-by-chunk playback.
     */
    fun syncMediaState(
        stitchedSource: String?,
        liveAudioUrl: String? = null,
        chunks: List<VideoChunkInfo>,
        totalDurationSec: Double,
        chunksDownloadComplete: Boolean = false,
    ) {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this) return
            stitchedVideoSource = stitchedSource
            liveAudioSource = liveAudioUrl
            allChunksDownloaded = chunksDownloadComplete || !stitchedSource.isNullOrBlank()
            if (totalDurationSec > 0.0) {
                totalDurationHintSec = maxOf(totalDurationHintSec, totalDurationSec)
            }

            // Prefer smooth live stream or full local file whenever available (zero chunk cuts!)
            if (!stitchedSource.isNullOrBlank() && (stitchedSource.startsWith("http") || chunks.isEmpty())) {
                chunkList = emptyList()
                currentChunkIndex = -1
                isPlayingStitched = true
                waitingForNextChunkIndex = null
                if (totalDurationHintSec > 0.0 && _uiState.value.durationSec < totalDurationHintSec) {
                    _uiState.update { it.copy(durationSec = totalDurationHintSec) }
                }
                loadMediaInternalLocked(stitchedSource)
                return
            }

            val validChunks = chunks.filter { File(it.path).let { f -> f.exists() && f.length() > 0L } }
            if (validChunks.isNotEmpty()) {
                chunkList = validChunks
                val maxDur = maxOf(totalDurationHintSec, validChunks.last().endSec)
                if (_uiState.value.durationSec < maxDur) {
                    _uiState.update { it.copy(durationSec = maxDur) }
                }

                if (currentChunkIndex < 0 && !isPlayingStitched) {
                    loadChunkLocked(0, seekLocalSec = 0.0)
                } else {
                    val waitingIdx = waitingForNextChunkIndex
                    if (waitingIdx != null && waitingIdx < chunkList.size) {
                        AppLogger.i(TAG, "Buffered chunk ${waitingIdx + 1} arrived — resuming playback")
                        loadChunkLocked(waitingIdx, seekLocalSec = 0.0)
                    } else if (waitingIdx != null && waitingIdx >= chunkList.size && allChunksDownloaded) {
                        waitingForNextChunkIndex = null
                        _uiState.update { it.copy(bufferingMessage = null) }
                    }
                }
            } else if (!stitchedSource.isNullOrBlank()) {
                chunkList = emptyList()
                currentChunkIndex = -1
                isPlayingStitched = true
                waitingForNextChunkIndex = null
                loadMediaInternalLocked(stitchedSource)
            }
        }
    }

    fun loadMedia(videoSource: String) {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this) return
            chunkList = emptyList()
            currentChunkIndex = -1
            liveAudioSource = null
            attachedAudioSource = null
            isPlayingStitched = true
            waitingForNextChunkIndex = null
            loadMediaInternalLocked(videoSource)
        }
    }

    private fun loadChunkLocked(index: Int, seekLocalSec: Double) {
        val chunk = chunkList.getOrNull(index) ?: return
        currentChunkIndex = index
        isPlayingStitched = false
        waitingForNextChunkIndex = null
        pendingSeekInChunkSec = seekLocalSec.takeIf { it > 0.2 }
        eofHandledForCurrentChunk = false
        loadMediaInternalLocked(chunk.path)
    }

    private fun loadMediaInternalLocked(videoSource: String) {
        if (loadedVideoSource == videoSource && _uiState.value.error == null) return

        pendingLoadVideo = videoSource
        if (!isSurfaceAttached) {
            AppLogger.i(TAG, "Queued loadMedia until Surface attaches (${videoSource.take(72)})")
            return
        }
        flushPendingLoadLocked()
    }

    private fun flushPendingLoadLocked() {
        val videoSource = pendingLoadVideo ?: return
        if (!isCreated || activeController !== this || !isSurfaceAttached) return
        if (loadedVideoSource == videoSource && _uiState.value.error == null && loadRequested) return

        pendingLoadVideo = null
        loadedVideoSource = videoSource
        isFileLoaded = false
        loadRequested = true
        hwdecNoRetried = false
        gpuFallbackTriggered = false
        currentSubLoadedPath = null
        attachedAudioSource = null
        lastMpvErrorLog = null

        closeActivePfdLocked()
        _uiState.update { it.copy(isFileLoaded = false, error = null) }

        // Peek container header independently BEFORE opening activePfd so activePfd stays at offset 0
        val headerBytes = peekHeaderBytes(videoSource)
        val profile = MpvCodecProfile.detectProactiveProfile(videoSource, headerBytes = headerBytes)
        if (profile == MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG) {
            hwdecNoRetried = true
            AppLogger.i(TAG, "Proactive software profile selected for ${videoSource.take(64)}")
        }
        applyDecodeProfileLocked(profile)

        if (videoSource.startsWith("content://")) {
            val parsedUri = Uri.parse(videoSource)
            val pfd = runCatching {
                context.contentResolver.openFileDescriptor(parsedUri, "r")
            }.getOrNull() ?: runCatching {
                context.contentResolver.openAssetFileDescriptor(parsedUri, "r")?.parcelFileDescriptor
            }.getOrNull()

            if (pfd != null) {
                activePfd = pfd
                val fdTarget = "fd://${pfd.fd}"
                loadedPlaybackTarget = fdTarget
                AppLogger.i(TAG, "Opening content URI in-place via $fdTarget (size=${pfd.statSize}, profile=$profile)")
                loadTargetInMpvLocked(fdTarget)
            } else {
                AppLogger.w(TAG, "Cannot open content URI in-place for playback: ${videoSource.take(80)}")
                _uiState.update {
                    it.copy(
                        isFileLoaded = false,
                        error = "Cannot read this video in place. Grant video storage permission or pick the file via SUBCOLAB's in-app picker.",
                    )
                }
            }
        } else {
            loadedPlaybackTarget = videoSource
            AppLogger.i(TAG, "Opening local media: ${videoSource.take(80)} (profile=$profile)")
            loadTargetInMpvLocked(videoSource)
        }
    }

    private fun loadTargetInMpvLocked(target: String) {
        awaitingStartFile = true
        runMpvSafe("loadMedia") {
            MPVLib.command(arrayOf("loadfile", target))
            MPVLib.setPropertyBoolean("pause", false)
        }
    }

    fun retryLoad() {
        synchronized(mpvLock) {
            val src = loadedVideoSource ?: pendingLoadVideo ?: stitchedVideoSource ?: return
            awaitingStartFile = false
            isFileLoaded = false
            attachedAudioSource = null
            currentSubLoadedPath = null
            loadedVideoSource = null
            loadedPlaybackTarget = null
            loadRequested = false
            hwdecNoRetried = false
            lastMpvErrorLog = null
            _uiState.update { it.copy(error = null) }
            loadMediaInternalLocked(src)
        }
    }

    fun reloadMediaSource(videoSource: String, audioSource: String? = null) {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this) return
            stitchedVideoSource = videoSource
            liveAudioSource = audioSource
            chunkList = emptyList()
            currentChunkIndex = -1
            isPlayingStitched = true
            waitingForNextChunkIndex = null
            awaitingStartFile = false
            isFileLoaded = false
            attachedAudioSource = null
            currentSubLoadedPath = null
            loadedVideoSource = null
            loadedPlaybackTarget = null
            loadRequested = false
            hwdecNoRetried = false
            lastMpvErrorLog = null
            _uiState.update { it.copy(error = null) }
            loadMediaInternalLocked(videoSource)
        }
    }

    fun prepareForNewVideo() {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this) return
            AppLogger.i(TAG, "Preparing player for switched queued video")
            runCatching { MPVLib.command(arrayOf("stop")) }
            runCatching { MPVLib.command(arrayOf("sub-remove")) }
            closeActivePfdLocked()
            loadedVideoSource = null
            loadedPlaybackTarget = null
            pendingLoadVideo = null
            isFileLoaded = false
            loadRequested = false
            awaitingStartFile = false
            hwdecNoRetried = false
            currentSubLoadedPath = null
            pendingEnSrtPath = null
            pendingEnCueCount = 0
            pendingOrigSrtPath = null
            pendingOrigCueCount = 0
            desiredSubMode = "en"
            chunkList = emptyList()
            currentChunkIndex = -1
            totalDurationHintSec = 0.0
            stitchedVideoSource = null
            liveAudioSource = null
            attachedAudioSource = null
            allChunksDownloaded = false
            isPlayingStitched = false
            waitingForNextChunkIndex = null
            pendingSeekInChunkSec = null
            eofHandledForCurrentChunk = false
            lastMpvErrorLog = null
            _uiState.update {
                it.copy(
                    isFileLoaded = false,
                    isPaused = false,
                    positionSec = 0.0,
                    durationSec = 0.0,
                    hasSubtitleTrack = false,
                    hasOrigSubtitleTrack = false,
                    activeSubtitleTrack = "en",
                    subtitlesEnabled = true,
                    bufferingMessage = "Opening next video...",
                    error = null,
                )
            }
        }
    }

    fun setUserSubtitleDelay(delaySec: Float) {
        synchronized(mpvLock) {
            userSubDelaySec = delaySec.toDouble().coerceIn(-15.0, 15.0)
            if (isCreated && activeController === this) {
                applyEffectiveSubDelayLocked()
            }
        }
    }

    fun setSubtitleFontSize(size: Int) {
        synchronized(mpvLock) {
            subFontSize = size.coerceIn(28, 72)
            if (isCreated && activeController === this) {
                runCatching { MPVLib.setPropertyString("sub-font-size", subFontSize.toString()) }
            }
        }
    }

    fun setSubtitleStyle(borderSize: Int, boxEnabled: Boolean) {
        synchronized(mpvLock) {
            subBorderSize = borderSize.coerceIn(0, 6)
            subBoxEnabled = boxEnabled
            if (isCreated && activeController === this) {
                applySubtitleAppearanceLocked()
            }
        }
    }

    private fun applyEffectiveSubDelayLocked() {
        val chunkOffset = if (currentChunkIndex >= 0 && !isPlayingStitched) {
            chunkList.getOrNull(currentChunkIndex)?.startSec ?: 0.0
        } else {
            0.0
        }
        runCatching { MPVLib.setPropertyDouble("sub-delay", userSubDelaySec - chunkOffset) }
    }

    private fun applySubtitleAppearanceLocked() {
        runCatching {
            MPVLib.setPropertyString("sub-font-size", subFontSize.coerceIn(28, 72).toString())
            MPVLib.setPropertyString("sub-border-size", subBorderSize.coerceIn(0, 6).toString())
            if (subBoxEnabled) {
                MPVLib.setPropertyString("sub-border-style", "background-box")
                MPVLib.setPropertyString("sub-back-color", "#99000000")
                MPVLib.setPropertyString("sub-shadow-offset", "0")
            } else {
                MPVLib.setPropertyString("sub-border-style", "outline-and-shadow")
                MPVLib.setPropertyString("sub-back-color", "#00000000")
                MPVLib.setPropertyString("sub-shadow-offset", "1")
            }
        }
    }

    fun syncLiveSubtitles(
        enSrtPath: String?,
        enCueCount: Int,
        origSrtPath: String? = null,
        origCueCount: Int = 0,
        origLangCode: String? = null,
    ) {
        pendingEnSrtPath = enSrtPath
        pendingEnCueCount = enCueCount
        pendingOrigSrtPath = origSrtPath
        pendingOrigCueCount = origCueCount

        val hasEn = !enSrtPath.isNullOrBlank() && enCueCount > 0 && File(enSrtPath).let { it.exists() && it.length() > 0L }
        val hasOrig = !origSrtPath.isNullOrBlank() && origCueCount > 0 && File(origSrtPath).let { it.exists() && it.length() > 0L }

        if (desiredSubMode == "orig" && !hasOrig && hasEn) {
            desiredSubMode = "en"
        }

        _uiState.update {
            it.copy(
                hasSubtitleTrack = hasEn,
                hasOrigSubtitleTrack = hasOrig,
                origLangCode = origLangCode ?: it.origLangCode,
                activeSubtitleTrack = desiredSubMode,
                subtitlesEnabled = desiredSubMode != "off",
            )
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyPendingSubtitlesInternal()
        } else {
            mainHandler.post { applyPendingSubtitlesInternal() }
        }
    }

    private fun applyPendingSubtitlesInternal() {
        if (!isCreated || activeController !== this || !isFileLoaded) return

        val enPath = pendingEnSrtPath?.takeIf { pendingEnCueCount > 0 && File(it).let { f -> f.exists() && f.length() > 0L } }
        val origPath = pendingOrigSrtPath?.takeIf { pendingOrigCueCount > 0 && File(it).let { f -> f.exists() && f.length() > 0L } }

        val targetPath = when (desiredSubMode) {
            "orig" -> origPath ?: enPath
            "off" -> currentSubLoadedPath ?: enPath ?: origPath
            else -> enPath ?: origPath
        } ?: return

        runMpvSafe("applyPendingSubtitles") {
            if (currentSubLoadedPath != targetPath) {
                if (currentSubLoadedPath != null) {
                    runCatching { MPVLib.command(arrayOf("sub-remove")) }
                }
                AppLogger.i(TAG, "sub-add $targetPath (mode=$desiredSubMode)")
                MPVLib.command(arrayOf("sub-add", targetPath, "select"))
                currentSubLoadedPath = targetPath
            } else {
                MPVLib.command(arrayOf("sub-reload"))
            }
            applyEffectiveSubDelayLocked()
            val visible = desiredSubMode != "off"
            MPVLib.setPropertyBoolean("sub-visibility", visible)
            _uiState.update {
                it.copy(
                    hasSubtitleTrack = enPath != null,
                    hasOrigSubtitleTrack = origPath != null,
                    subtitlesEnabled = visible,
                    activeSubtitleTrack = desiredSubMode,
                )
            }
        }
    }

    fun cycleSubtitles() {
        val st = _uiState.value
        val nextMode = when {
            st.hasOrigSubtitleTrack -> when (desiredSubMode) {
                "en" -> "orig"
                "orig" -> "off"
                else -> "en"
            }
            else -> if (desiredSubMode == "off") "en" else "off"
        }
        setSubtitleTrack(nextMode)
    }

    fun setSubtitleTrack(mode: String) {
        desiredSubMode = when (mode) {
            "orig" -> if (_uiState.value.hasOrigSubtitleTrack) "orig" else "en"
            "off" -> "off"
            else -> "en"
        }
        val visible = desiredSubMode != "off"
        _uiState.update {
            it.copy(
                subtitlesEnabled = visible,
                activeSubtitleTrack = desiredSubMode,
            )
        }
        if (isCreated && activeController === this && isFileLoaded) {
            applyPendingSubtitlesInternal()
        }
    }

    fun toggleSubtitles() {
        cycleSubtitles()
    }

    fun setPaused(paused: Boolean) {
        if (!isCreated || activeController !== this) return
        runMpvSafe("setPaused($paused)") {
            MPVLib.setPropertyBoolean("pause", paused)
        }
    }

    fun togglePlayPause() {
        val currentlyPaused = _uiState.value.isPaused
        setPaused(!currentlyPaused)
    }

    fun seekAbsolute(seconds: Double) {
        synchronized(mpvLock) {
            if (!isCreated || activeController !== this) return
            val target = maxOf(0.0, seconds)
            if (currentChunkIndex < 0 || isPlayingStitched || chunkList.isEmpty()) {
                runMpvSafe("seekAbsolute($target)") {
                    MPVLib.command(arrayOf("seek", target.toString(), "absolute"))
                }
                return
            }

            val maxReadySec = chunkList.last().endSec
            val clampedTarget = target.coerceAtMost(maxOf(0.0, maxReadySec - 0.3))
            val targetIdx = chunkList.indexOfFirst { clampedTarget <= it.endSec + 0.05 }
                .takeIf { it >= 0 } ?: chunkList.lastIndex
            val targetChunk = chunkList[targetIdx]
            val localSec = (clampedTarget - targetChunk.startSec)
                .coerceIn(0.0, maxOf(0.0, targetChunk.endSec - targetChunk.startSec - 0.3))

            if (targetIdx == currentChunkIndex) {
                eofHandledForCurrentChunk = false
                runMpvSafe("seekAbsolute($localSec)") {
                    MPVLib.command(arrayOf("seek", localSec.toString(), "absolute"))
                }
            } else {
                AppLogger.i(TAG, "Cross-chunk seek -> ${clampedTarget.toInt()}s (chunk ${targetIdx + 1}, local=${localSec.toInt()}s)")
                loadChunkLocked(targetIdx, seekLocalSec = localSec)
            }
        }
    }

    fun release() {
        synchronized(mpvLock) {
            releaseInternalLocked()
        }
    }

    private fun closeActivePfdLocked() {
        runCatching { activePfd?.close() }
        activePfd = null
    }

    private fun releaseInternalLocked() {
        AppLogger.i(TAG, "Releasing libmpv controller (wasCreated=$isCreated, isActive=${activeController === this})")
        loadedVideoSource = null
        loadedPlaybackTarget = null
        pendingLoadVideo = null
        isFileLoaded = false
        loadRequested = false
        awaitingStartFile = false
        isSurfaceAttached = false
        currentSubLoadedPath = null
        pendingEnSrtPath = null
        pendingEnCueCount = 0
        pendingOrigSrtPath = null
        pendingOrigCueCount = 0
        desiredSubMode = "en"
        chunkList = emptyList()
        currentChunkIndex = -1
        totalDurationHintSec = 0.0
        stitchedVideoSource = null
        liveAudioSource = null
        attachedAudioSource = null
        allChunksDownloaded = false
        isPlayingStitched = false
        waitingForNextChunkIndex = null
        pendingSeekInChunkSec = null
        eofHandledForCurrentChunk = false
        pendingSurface = null
        attachedSurfaceRef = null
        gpuFallbackTriggered = false
        lastMpvErrorLog = null

        val wasActiveInstance = isCreated && activeController === this
        isCreated = false
        if (wasActiveInstance) {
            activeController = null
            runCatching { MPVLib.command(arrayOf("stop")) }
            runCatching { MPVLib.setPropertyString("vo", "null") }
            runCatching { MPVLib.removeObserver(observer) }
            runCatching { MPVLib.removeLogObserver(logObserver) }
            runCatching { MPVLib.detachSurface() }
            runCatching { MPVLib.destroy() }
        }
        closeActivePfdLocked()
        ioScope.cancel()
        _uiState.value = PlayerUiState()
    }

    private inline fun runMpvSafe(opName: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            AppLogger.e(TAG, "MPVLib.$opName failed", t)
            _uiState.update { it.copy(error = "$opName failed: ${t.message ?: t::class.simpleName}") }
        }
    }
}
