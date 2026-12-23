package com.subcolab.android.media

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.TempCacheSweeper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.URI
import kotlin.math.min

enum class SiteProtocolKind {
    YOUTUBE,
    NON_YT_HLS_OR_DASH,
    NON_YT_PROGRESSIVE_HTTP,
}

enum class SmartDownloaderMode {
    ARIA2C_MULTI,
    YTDLP_NATIVE_CONCURRENT,
}

enum class DownloadErrorDiagnosis {
    FATAL_NO_RETRY,
    RATE_LIMIT_OR_BOT_CHECK,
    PARALLEL_REJECT_OR_TIMEOUT,
    EXPIRED_SIGNED_URL,
    NETWORK_DROP,
    RANGE_OR_CORRUPT_416,
}

data class SmartDownloadPlan(
    val attemptNumber: Int,
    val protocolKind: SiteProtocolKind,
    val downloaderMode: SmartDownloaderMode,
    val streamCount: Int,
    val useContinue: Boolean = true,
    val retries: Int = 3,
    val fragmentRetries: Int = 3,
    val retrySleep: String? = null,
    val forceIpv4: Boolean = true,
    val desktopUa: Boolean = false,
    val cleanAria2ControlBeforeRun: Boolean = false,
    val cleanAllPartBeforeRun: Boolean = false,
    val waitForConnectivityBeforeRun: Boolean = false,
    val diagnosisReason: String? = null,
)

class ResumableDownloadException(
    val partialOutputPath: String?,
    val lastProgressPercent: Int,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

object SmartDownloadExecutor {
    private const val TAG = "SmartDownloadExecutor"
    const val MAX_ATTEMPTS = 5
    const val MAX_RATE_LIMIT_ATTEMPTS = 2
    const val MAX_NON_YT_STREAMS = 4
    const val YOUTUBE_MAX_FRAGMENTS = 4
    private const val CONNECTIVITY_WAIT_TIMEOUT_MS = 60_000L

    private val ARIA2_SUMMARY_REGEX = Regex(
        """\[#[^\s\]]+[^\]]*?\((\d{1,3})%\)[^\]]*]""",
        RegexOption.IGNORE_CASE,
    )
    private val ARIA2_DL_REGEX = Regex("""\bDL:([0-9]+(?:\.[0-9]+)?\s*[KMGT]?i?B(?:/s)?)""", RegexOption.IGNORE_CASE)
    private val ARIA2_ETA_REGEX = Regex("""\bETA:([0-9dhms:]+)""", RegexOption.IGNORE_CASE)

    fun isYouTubeHost(url: String): Boolean {
        val raw = url.trim()
        if (raw.isBlank()) return false
        val host = runCatching { URI(raw).host?.lowercase().orEmpty() }.getOrDefault("")
        val target = if (host.isNotBlank()) host else raw.lowercase()
        return target == "youtu.be" ||
            target.endsWith(".youtu.be") ||
            target == "youtube.com" ||
            target.endsWith(".youtube.com") ||
            target == "music.youtube.com" ||
            target == "googlevideo.com" ||
            target.endsWith(".googlevideo.com") ||
            target == "youtube-nocookie.com" ||
            target.endsWith(".youtube-nocookie.com")
    }

    fun isHlsOrDashUrl(
        url: String,
        protocolHint: String? = null,
        extHint: String? = null,
    ): Boolean {
        val lowerUrl = url.lowercase()
        val pathPart = lowerUrl.substringBefore('?').substringBefore('#')
        val proto = protocolHint.orEmpty().lowercase()
        val ext = extHint.orEmpty().lowercase()
        if (pathPart.endsWith(".m3u8") || pathPart.endsWith(".mpd") ||
            lowerUrl.contains(".m3u8?") || lowerUrl.contains(".mpd?")
        ) {
            return true
        }
        if (proto.contains("m3u8") || proto.contains("hls") || proto.contains("dash") || proto == "http_dash_segments") {
            return true
        }
        return ext == "m3u8" || ext == "mpd"
    }

    fun classifySiteProtocol(
        url: String,
        protocolHint: String? = null,
        extHint: String? = null,
    ): SiteProtocolKind {
        if (isYouTubeHost(url)) return SiteProtocolKind.YOUTUBE
        if (isHlsOrDashUrl(url, protocolHint, extHint)) return SiteProtocolKind.NON_YT_HLS_OR_DASH
        return SiteProtocolKind.NON_YT_PROGRESSIVE_HTTP
    }

    fun clampNonYoutubeStreams(requested: Int): Int = when {
        requested <= 1 -> 1
        requested <= 2 -> 2
        else -> MAX_NON_YT_STREAMS
    }

    fun buildAria2DownloaderArgs(streamCount: Int): String {
        val n = clampNonYoutubeStreams(streamCount)
        return "aria2c:-c -x $n -s $n -k 2M --min-split-size=2M --file-allocation=none --summary-interval=1 --console-log-level=notice"
    }

    /**
     * Parses aria2c progress lines such as:
     * `[#7f3a9b 12MiB/100MiB(12%) CN:8 DL:4.2MiB ETA:20s]`
     */
    fun parseAria2ProgressLine(line: String): YtDlpTransferProgress? {
        if (!line.contains("[#") || !line.contains("%)")) return null
        val match = ARIA2_SUMMARY_REGEX.find(line) ?: return null
        val pct = match.groupValues.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: return null
        val rawDl = ARIA2_DL_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim()
        val speed = rawDl?.takeIf { it.isNotBlank() && !it.equals("0B", ignoreCase = true) }?.let {
            if (it.endsWith("/s", ignoreCase = true)) it else "${it}/s"
        }
        val rawEta = ARIA2_ETA_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim()
        val eta = rawEta?.takeIf { it.isNotBlank() && it != "--" && !it.equals("unknown", ignoreCase = true) }
        return YtDlpTransferProgress(
            percent = pct,
            etaText = eta,
            speedText = speed,
        )
    }

    fun buildInitialPlan(
        url: String,
        turboMultiStreamEnabled: Boolean,
        nonYoutubeStreamCount: Int,
        protocolHint: String? = null,
        extHint: String? = null,
        forceIpv4: Boolean = true,
        desktopUa: Boolean = false,
    ): SmartDownloadPlan {
        val kind = classifySiteProtocol(url, protocolHint, extHint)
        val clampedStreams = clampNonYoutubeStreams(nonYoutubeStreamCount)
        return when {
            !turboMultiStreamEnabled -> SmartDownloadPlan(
                attemptNumber = 1,
                protocolKind = kind,
                downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                streamCount = YOUTUBE_MAX_FRAGMENTS,
                useContinue = true,
                retries = 3,
                fragmentRetries = 3,
                forceIpv4 = forceIpv4,
                desktopUa = desktopUa,
            )
            kind == SiteProtocolKind.YOUTUBE -> SmartDownloadPlan(
                attemptNumber = 1,
                protocolKind = kind,
                downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                streamCount = YOUTUBE_MAX_FRAGMENTS,
                useContinue = true,
                retries = 3,
                fragmentRetries = 3,
                forceIpv4 = forceIpv4,
                desktopUa = desktopUa,
            )
            kind == SiteProtocolKind.NON_YT_HLS_OR_DASH -> SmartDownloadPlan(
                attemptNumber = 1,
                protocolKind = kind,
                downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                streamCount = clampedStreams,
                useContinue = true,
                retries = 3,
                fragmentRetries = 3,
                forceIpv4 = forceIpv4,
                desktopUa = desktopUa,
            )
            else -> SmartDownloadPlan(
                attemptNumber = 1,
                protocolKind = kind,
                downloaderMode = SmartDownloaderMode.ARIA2C_MULTI,
                streamCount = clampedStreams,
                useContinue = true,
                retries = 3,
                fragmentRetries = 3,
                forceIpv4 = forceIpv4,
                desktopUa = desktopUa,
            )
        }
    }

    const val ACTIONABLE_PLAYLIST_ERROR =
        "Playlist is private or account-only (like Liked Music LM). Set it to Unlisted/Public, export as CSV, or import cookies.txt in Settings."

    fun isPlaylistOrPrivacyFatalError(errorText: String): Boolean {
        val lower = errorText.lowercase()
        val isBotCheck = lower.contains("not a bot") || lower.contains("captcha") || lower.contains("bot check")
        return lower.contains("the playlist does not exist") ||
            lower.contains("this playlist is private") ||
            lower.contains("playlist is private") ||
            lower.contains("this playlist is unviewable") ||
            lower.contains("playlist is unviewable") ||
            lower.contains("private video") ||
            lower.contains("this video is private") ||
            (lower.contains("sign in to confirm") && !isBotCheck) ||
            lower.contains("login required")
    }

    fun buildPlaylistAccessErrorMessage(rawError: String, url: String? = null): String? {
        val lower = rawError.lowercase()
        val isAccountOnlyUrl = !url.isNullOrBlank() &&
            com.subcolab.android.util.UrlUnwrapper.isAccountOnlyPlaylistUrl(url)
        val isPlaylistError = isAccountOnlyUrl || isPlaylistOrPrivacyFatalError(lower)
        return if (isPlaylistError) ACTIONABLE_PLAYLIST_ERROR else null
    }

    fun classifyDownloadError(
        errorText: String,
        hadDownloadedBytes: Boolean,
        usedAria2OrParallel: Boolean,
    ): DownloadErrorDiagnosis {
        val lower = errorText.lowercase()

        // Fatal Guard — stop immediately, never retry
        val isFatal = isPlaylistOrPrivacyFatalError(lower) ||
            lower.contains("video unavailable") ||
            lower.contains("this video is unavailable") ||
            lower.contains("copyright") ||
            lower.contains("blocked it in your country") ||
            lower.contains("unsupported url") ||
            lower.contains("enospc") ||
            lower.contains("no space left on device") ||
            lower.contains("not enough space") ||
            lower.contains("http error 404") ||
            lower.contains("404 not found") ||
            lower.contains("status code 404")
        if (isFatal) return DownloadErrorDiagnosis.FATAL_NO_RETRY

        // Diagnosis D — HTTP 416 or corrupted partial / size mismatch -> clean restart from 0%
        val is416OrCorrupt = lower.contains("416") ||
            lower.contains("range not satisfiable") ||
            lower.contains("content-length mismatch") ||
            lower.contains("file size mismatch") ||
            lower.contains("unable to continue") ||
            lower.contains("moov atom not found") ||
            lower.contains("invalid data found when processing input")
        if (is416OrCorrupt) return DownloadErrorDiagnosis.RANGE_OR_CORRUPT_416

        // HTTP 429 / bot-check / captcha / non-resumed 403 -> fail fast after 1-2 short backoff retries
        val isRateLimitOrBot = lower.contains("429") ||
            lower.contains("too many requests") ||
            lower.contains("rate limit") ||
            lower.contains("not a bot") ||
            lower.contains("captcha") ||
            lower.contains("bot check") ||
            (!hadDownloadedBytes && (lower.contains("http error 403") || lower.contains("status code 403")))
        if (isRateLimitOrBot) return DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK

        // Explicit parallel/aria2/TLS/fragment rejection -> Step down connections & resume
        val isRateOrParallelReject = lower.contains("aria2c exited") ||
            lower.contains("external downloader") ||
            lower.contains("ssl") ||
            lower.contains("tls") ||
            lower.contains("handshake") ||
            lower.contains("fragment") ||
            lower.contains("connection reset") ||
            (usedAria2OrParallel && (lower.contains("403") || lower.contains("forbidden")))
        if (isRateOrParallelReject) return DownloadErrorDiagnosis.PARALLEL_REJECT_OR_TIMEOUT

        // Diagnosis B — Expired signed CDN URL mid-download (403/401/410 after bytes downloaded)
        val isAuthOrGone = lower.contains("403") ||
            lower.contains("forbidden") ||
            lower.contains("401") ||
            lower.contains("unauthorized") ||
            lower.contains("410") ||
            lower.contains("gone") ||
            lower.contains("expired")
        if (isAuthOrGone && hadDownloadedBytes) {
            return DownloadErrorDiagnosis.EXPIRED_SIGNED_URL
        }

        // Diagnosis C — Network drop / socket timeout / DNS drop -> Wait connectivity + resume
        val isNetDrop = lower.contains("timed out") ||
            lower.contains("timeout") ||
            lower.contains("network is unreachable") ||
            lower.contains("unable to resolve host") ||
            lower.contains("failed to resolve") ||
            lower.contains("no address associated") ||
            lower.contains("connection refused") ||
            lower.contains("connection aborted") ||
            lower.contains("broken pipe") ||
            lower.contains("unexpected eof") ||
            lower.contains("socket") ||
            lower.contains("incomplete read")
        if (isNetDrop) return DownloadErrorDiagnosis.NETWORK_DROP

        return if (isAuthOrGone) {
            DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK
        } else {
            DownloadErrorDiagnosis.PARALLEL_REJECT_OR_TIMEOUT
        }
    }

    /**
     * Computes the next diagnostic recovery step given the previous [currentPlan] and [diagnosis].
     * Returns `null` if [diagnosis] is fatal or [currentPlan.attemptNumber] >= [MAX_ATTEMPTS].
     */
    fun planNextRecoveryStep(
        currentPlan: SmartDownloadPlan,
        diagnosis: DownloadErrorDiagnosis,
    ): SmartDownloadPlan? {
        if (diagnosis == DownloadErrorDiagnosis.FATAL_NO_RETRY) return null
        if (currentPlan.attemptNumber >= MAX_ATTEMPTS) return null
        val nextAttempt = currentPlan.attemptNumber + 1

        return when (diagnosis) {
            DownloadErrorDiagnosis.FATAL_NO_RETRY -> null

            DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK -> {
                if (currentPlan.attemptNumber >= MAX_RATE_LIMIT_ATTEMPTS) return null
                currentPlan.copy(
                    attemptNumber = nextAttempt,
                    downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                    streamCount = 1,
                    useContinue = true,
                    retries = 2,
                    fragmentRetries = 2,
                    retrySleep = "exp=2::8",
                    forceIpv4 = true,
                    cleanAria2ControlBeforeRun = currentPlan.downloaderMode == SmartDownloaderMode.ARIA2C_MULTI,
                    cleanAllPartBeforeRun = false,
                    waitForConnectivityBeforeRun = false,
                    diagnosisReason = "HTTP 403/429 or bot check -> 1 short backoff retry before failing fast",
                )
            }

            DownloadErrorDiagnosis.RANGE_OR_CORRUPT_416 -> currentPlan.copy(
                attemptNumber = nextAttempt,
                downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                streamCount = 1,
                useContinue = false,
                retries = 10,
                fragmentRetries = 10,
                retrySleep = "linear=1::2",
                forceIpv4 = true,
                cleanAria2ControlBeforeRun = true,
                cleanAllPartBeforeRun = true,
                waitForConnectivityBeforeRun = false,
                diagnosisReason = "HTTP 416 / partial mismatch -> restarting clean from 0%",
            )

            DownloadErrorDiagnosis.PARALLEL_REJECT_OR_TIMEOUT -> {
                if (currentPlan.downloaderMode == SmartDownloaderMode.ARIA2C_MULTI) {
                    currentPlan.copy(
                        attemptNumber = nextAttempt,
                        downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                        streamCount = YOUTUBE_MAX_FRAGMENTS,
                        useContinue = true,
                        retries = 5,
                        fragmentRetries = 5,
                        cleanAria2ControlBeforeRun = true,
                        cleanAllPartBeforeRun = false,
                        waitForConnectivityBeforeRun = false,
                        diagnosisReason = "Multi-stream rejected -> stepping down aria2c to native yt-dlp (--continue -N 4)",
                    )
                } else if (currentPlan.streamCount > 2) {
                    currentPlan.copy(
                        attemptNumber = nextAttempt,
                        downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                        streamCount = 2,
                        useContinue = true,
                        retries = 6,
                        fragmentRetries = 6,
                        cleanAria2ControlBeforeRun = false,
                        cleanAllPartBeforeRun = false,
                        waitForConnectivityBeforeRun = false,
                        diagnosisReason = "Parallel fragments rejected -> stepping down to -N 2 (--continue)",
                    )
                } else {
                    currentPlan.copy(
                        attemptNumber = nextAttempt,
                        downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                        streamCount = 1,
                        useContinue = true,
                        retries = 10,
                        fragmentRetries = 10,
                        retrySleep = "linear=1::2",
                        forceIpv4 = true,
                        desktopUa = nextAttempt >= 4,
                        cleanAria2ControlBeforeRun = false,
                        cleanAllPartBeforeRun = false,
                        waitForConnectivityBeforeRun = false,
                        diagnosisReason = "Stepping down to single stream (-N 1 --retries 10 --force-ipv4)",
                    )
                }
            }

            DownloadErrorDiagnosis.EXPIRED_SIGNED_URL -> currentPlan.copy(
                attemptNumber = nextAttempt,
                downloaderMode = SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT,
                streamCount = min(currentPlan.streamCount, YOUTUBE_MAX_FRAGMENTS),
                useContinue = true,
                retries = 6,
                fragmentRetries = 6,
                forceIpv4 = true,
                desktopUa = true,
                cleanAria2ControlBeforeRun = currentPlan.downloaderMode == SmartDownloaderMode.ARIA2C_MULTI,
                cleanAllPartBeforeRun = false,
                waitForConnectivityBeforeRun = false,
                diagnosisReason = "CDN URL expired/403 mid-download -> re-extracting fresh URL & resuming",
            )

            DownloadErrorDiagnosis.NETWORK_DROP -> currentPlan.copy(
                attemptNumber = nextAttempt,
                downloaderMode = if (currentPlan.downloaderMode == SmartDownloaderMode.ARIA2C_MULTI) {
                    SmartDownloaderMode.ARIA2C_MULTI
                } else {
                    SmartDownloaderMode.YTDLP_NATIVE_CONCURRENT
                },
                streamCount = min(currentPlan.streamCount, YOUTUBE_MAX_FRAGMENTS),
                useContinue = true,
                retries = 10,
                fragmentRetries = 10,
                retrySleep = "linear=1::2",
                cleanAria2ControlBeforeRun = false,
                cleanAllPartBeforeRun = false,
                waitForConnectivityBeforeRun = true,
                diagnosisReason = "Network dropped -> waiting for connectivity & resuming",
            )
        }
    }

    fun applyPlanToYtDlpRequest(
        req: com.yausername.youtubedl_android.YoutubeDLRequest,
        plan: SmartDownloadPlan,
    ) {
        if (plan.useContinue) {
            req.addOption("--continue")
        } else {
            req.addOption("--no-part")
            req.addOption("--force-overwrites")
        }
        if (plan.downloaderMode == SmartDownloaderMode.ARIA2C_MULTI) {
            req.addOption("--downloader", "aria2c")
            req.addOption("--downloader-args", buildAria2DownloaderArgs(plan.streamCount))
        } else {
            req.addOption("--concurrent-fragments", plan.streamCount.coerceIn(1, MAX_NON_YT_STREAMS).toString())
        }
        req.addOption("--retries", plan.retries.toString())
        req.addOption("--fragment-retries", plan.fragmentRetries.toString())
        if (!plan.retrySleep.isNullOrBlank()) {
            req.addOption("--retry-sleep", plan.retrySleep)
        }
        if (plan.forceIpv4) {
            req.addOption("--force-ipv4")
        }
    }

    fun prepareTargetFilesForPlan(targetFile: File, plan: SmartDownloadPlan) {
        if (plan.cleanAllPartBeforeRun) {
            TempCacheSweeper.cleanupPartialDownloadSiblings(targetFile, deleteTargetToo = true)
        } else if (plan.cleanAria2ControlBeforeRun) {
            TempCacheSweeper.cleanupAria2ControlOnly(targetFile)
        }
    }

    suspend fun waitForConnectivityAndBackoff(
        context: Context?,
        attemptNumber: Int,
        onStatus: ((String) -> Unit)? = null,
    ) {
        currentCoroutineContext().ensureActive()
        val backoffMs = (1500L shl (attemptNumber - 1).coerceIn(0, 3)).coerceAtMost(8000L)
        if (context != null && !isNetworkConnected(context)) {
            AppLogger.i(TAG, "Waiting up to 60s for network restoration before resume...")
            onStatus?.invoke("Network dropped — waiting for reconnection...")
            val cm = runCatching {
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            }.getOrNull()
            if (cm != null) {
                val restored = CompletableDeferred<Unit>()
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        restored.complete(Unit)
                    }
                }
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                runCatching { cm.registerNetworkCallback(request, callback) }
                try {
                    if (isNetworkConnected(context)) {
                        restored.complete(Unit)
                    }
                    withTimeoutOrNull(CONNECTIVITY_WAIT_TIMEOUT_MS) {
                        restored.await()
                    }
                } finally {
                    runCatching { cm.unregisterNetworkCallback(callback) }
                }
            } else {
                delay(min(CONNECTIVITY_WAIT_TIMEOUT_MS, backoffMs * 2))
            }
        }
        currentCoroutineContext().ensureActive()
        delay(backoffMs)
    }

    private fun isNetworkConnected(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }
}
