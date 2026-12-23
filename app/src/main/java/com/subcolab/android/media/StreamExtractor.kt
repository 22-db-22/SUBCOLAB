package com.subcolab.android.media

import android.content.Context
import com.subcolab.android.model.AudioFormatOption
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.MediaClipSection
import com.subcolab.android.model.SubtitleCue
import com.subcolab.android.model.VideoChunkInfo
import com.subcolab.android.model.VideoFormatOption
import com.subcolab.android.model.VideoFormatTier
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.MediaDateFormatter
import com.subcolab.android.util.TempCacheSweeper
import com.subcolab.android.util.ThumbnailHelper
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.Base64
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class SubtitleTrackCandidate(
    val lang: String,
    val ext: String,
    val url: String,
    val name: String? = null,
)

sealed class SubtitleStrategy {
    data object UseWhisperGpu : SubtitleStrategy()
    data class UseDirectEnglish(val track: SubtitleTrackCandidate) : SubtitleStrategy()
    data class TranslateManualSubtitles(val track: SubtitleTrackCandidate, val sourceLang: String) : SubtitleStrategy()
}

data class ResolvedStreamInfo(
    val title: String?,
    val durationSec: Double,
    val videoUrl: String,
    val audioUrl: String?,
    val httpHeaders: Map<String, String>,
    val canUseMpegTs: Boolean,
    val clientUsed: String,
    val manualSubtitles: List<SubtitleTrackCandidate> = emptyList(),
    val thumbnailUrl: String? = null,
)

data class InspectedMediaFormats(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val uploadYear: String? = null,
    val uploadDate: String? = null,
    val durationSec: Double = 0.0,
    val thumbnailUrl: String? = null,
    val videoUrlForFrame: String? = null,
    val httpHeaders: Map<String, String> = emptyMap(),
    val audioFormats: List<AudioFormatOption> = emptyList(),
    val videoHeights: List<Int> = emptyList(),
    val videoFormatOptions: List<VideoFormatOption> = emptyList(),
    val manualSubtitles: List<SubtitleTrackCandidate> = emptyList(),
)

data class PlaylistEntry(
    val url: String,
    val title: String? = null,
)

data class PlaylistInspectionResult(
    val title: String? = null,
    val entries: List<PlaylistEntry> = emptyList(),
    val errorMessage: String? = null,
)

data class YtDlpTransferProgress(
    val percent: Int = 0,
    val etaText: String? = null,
    val speedText: String? = null,
    val itemIndex: Int = 0,
    val itemTotal: Int = 0,
)

internal data class FfmpegProgressAccumulator(
    val outTimeSec: Double = 0.0,
    val totalSizeBytes: Long = 0L,
    val speedMultiplier: Double = 0.0,
)

class StreamExtractor(private val appContext: Context? = null) {

    companion object {
        private const val TAG = "StreamExtractor"
        // Ordered fastest-working first based on real mobile carrier/Wi-Fi results (skip deprecated tv_embedded)
        private val FAST_CLIENTS = listOf("default", "mweb", "android_vr")
        private val ytdlUpdateMutex = Mutex()
        private const val PREF_YTDLP = "subcolab_ytdlp_meta"
        private const val KEY_LAST_UPDATE_MS = "last_ytdlp_update_ms"
        private const val UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val FAILED_RETRY_COOLDOWN_MS = 60_000L
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        @Volatile
        private var lastFailedUpdateAttemptMs: Long = 0L

        fun hasNonEnglishScript(text: String): Boolean {
            return text.any { ch -> ch.code > 0x024F && ch.isLetter() }
        }

        fun combineEnglishAndOriginalTitle(original: String, englishTranslated: String?): String {
            val orig = original.replace(Regex("\\s+"), " ").trim()
            if (orig.isBlank()) return ""
            if (!hasNonEnglishScript(orig)) return orig
            val en = englishTranslated?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (en.isBlank() || en.equals(orig, ignoreCase = true) || !en.any { it.isLetterOrDigit() }) {
                return orig
            }
            if (orig.contains(en, ignoreCase = true)) {
                return orig
            }
            return "$en ($orig)"
        }

        internal fun parseGoogleTranslateGtxTitle(rawJson: String): String? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val root = Json.parseToJsonElement(rawJson).jsonArray
                val segments = root.getOrNull(0)?.jsonArray ?: return@runCatching null
                val out = buildString {
                    for (segEl in segments) {
                        val segArr = segEl.jsonArray
                        val chunk = segArr.getOrNull(0)?.jsonPrimitive?.contentOrNull
                        if (!chunk.isNullOrEmpty()) append(chunk)
                    }
                }.replace(Regex("\\s+"), " ").trim()
                out.takeIf { it.isNotBlank() }
            }.getOrNull()
        }

        private val YTDLP_PERCENT_REGEX = Regex("""(\d+(?:\.\d+)?)%""")
        private val YTDLP_SPEED_REGEX = Regex("""\bat\s+([^\s]+/s)\b""", RegexOption.IGNORE_CASE)
        private val YTDLP_ETA_REGEX = Regex("""\bETA\s+(\d{1,2}:\d{2}(?::\d{2})?)""", RegexOption.IGNORE_CASE)
        private val YTDLP_ITEM_REGEX = Regex("""\[download\]\s+Downloading\s+(?:item|video)\s+(\d+)\s+of\s+(\d+)""", RegexOption.IGNORE_CASE)

        fun formatEtaSeconds(etaSec: Long): String? {
            if (etaSec <= 0L) return null
            val total = etaSec.coerceAtMost(86_400L * 7L)
            val hrs = total / 3600L
            val mins = (total % 3600L) / 60L
            val secs = total % 60L
            return if (hrs > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
        }

        fun parseYtDlpTransferProgress(
            progress: Float,
            etaInSeconds: Long,
            line: String,
        ): YtDlpTransferProgress {
            val itemMatch = YTDLP_ITEM_REGEX.find(line)
            val itemIndex = itemMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val itemTotal = itemMatch?.groupValues?.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            SmartDownloadExecutor.parseAria2ProgressLine(line)?.let { aria ->
                return aria.copy(
                    itemIndex = itemIndex,
                    itemTotal = itemTotal,
                )
            }
            val pctFromLine = YTDLP_PERCENT_REGEX.find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val resolvedPct = when {
                progress in 0f..100f -> progress.toInt()
                pctFromLine != null -> pctFromLine.toInt().coerceIn(0, 100)
                else -> -1
            }
            val speed = YTDLP_SPEED_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }
            val etaFromLine = YTDLP_ETA_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim()
            val eta = etaFromLine?.takeIf { it.isNotBlank() && it != "Unknown" }
                ?: formatEtaSeconds(etaInSeconds)
            return YtDlpTransferProgress(
                percent = resolvedPct.coerceIn(0, 100),
                etaText = eta,
                speedText = speed,
                itemIndex = itemIndex,
                itemTotal = itemTotal,
            )
        }

        internal fun parseFfmpegOutTimeSec(key: String, rawValue: String): Double? {
            val valStr = rawValue.trim()
            if (valStr.isEmpty() || valStr.equals("N/A", ignoreCase = true)) return null
            return when (key) {
                "out_time_us" -> valStr.toLongOrNull()?.takeIf { it >= 0L }?.let { it / 1_000_000.0 }
                "out_time" -> {
                    val parts = valStr.split(':')
                    if (parts.size != 3) null else {
                        val h = parts[0].toLongOrNull() ?: return null
                        val m = parts[1].toLongOrNull() ?: return null
                        val s = parts[2].toDoubleOrNull() ?: return null
                        (h * 3600.0 + m * 60.0 + s).coerceAtLeast(0.0)
                    }
                }
                else -> null
            }
        }

        internal fun parseFfmpegProgressLine(
            line: String,
            current: FfmpegProgressAccumulator,
            targetDurationSec: Double,
            elapsedWallMs: Long,
        ): Pair<FfmpegProgressAccumulator, YtDlpTransferProgress?> {
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) return current to null
            val key = line.substring(0, eqIdx).trim()
            val value = line.substring(eqIdx + 1).trim()
            var next = current
            when (key) {
                "out_time_us", "out_time" -> {
                    parseFfmpegOutTimeSec(key, value)?.let { sec ->
                        next = next.copy(outTimeSec = maxOf(next.outTimeSec, sec))
                    }
                }
                "total_size" -> {
                    value.toLongOrNull()?.takeIf { it >= 0L }?.let { bytes ->
                        next = next.copy(totalSizeBytes = bytes)
                    }
                }
                "speed" -> {
                    val mult = value.removeSuffix("x").removeSuffix("X").trim().toDoubleOrNull()
                    if (mult != null && mult > 0.0) {
                        next = next.copy(speedMultiplier = mult)
                    }
                }
                "progress" -> {
                    val isDone = value.equals("end", ignoreCase = true)
                    val pct = when {
                        isDone -> 100
                        targetDurationSec > 0.0 -> ((next.outTimeSec / targetDurationSec) * 100.0).toInt().coerceIn(0, 99)
                        else -> 0
                    }
                    val etaText = if (!isDone && targetDurationSec > 0.0 && next.speedMultiplier > 0.05) {
                        val remMediaSec = (targetDurationSec - next.outTimeSec).coerceAtLeast(0.0)
                        val etaSec = (remMediaSec / next.speedMultiplier).toLong()
                        formatEtaSeconds(etaSec)
                    } else null
                    val speedText = when {
                        next.totalSizeBytes > 0L && elapsedWallMs >= 500L -> {
                            val bytesPerSec = next.totalSizeBytes * 1000.0 / elapsedWallMs.toDouble()
                            if (bytesPerSec >= 1024.0 * 1024.0) {
                                String.format(Locale.US, "%.2f MiB/s", bytesPerSec / (1024.0 * 1024.0))
                            } else {
                                String.format(Locale.US, "%.0f KiB/s", bytesPerSec / 1024.0)
                            }
                        }
                        next.speedMultiplier > 0.0 -> String.format(Locale.US, "%.1fx", next.speedMultiplier)
                        else -> null
                    }
                    return next to YtDlpTransferProgress(
                        percent = pct,
                        etaText = etaText,
                        speedText = speedText,
                    )
                }
            }
            return next to null
        }

        internal fun parseSegmentsCsvLine(line: String): Triple<String, Double, Double>? {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split(',')
            if (parts.size < 3) return null
            val filename = parts.dropLast(2).joinToString(",").trim()
            val start = parts[parts.size - 2].trim().toDoubleOrNull() ?: return null
            val end = parts[parts.size - 1].trim().toDoubleOrNull() ?: return null
            if (filename.isBlank() || end <= start) return null
            return Triple(filename, start, end)
        }

        internal fun isCodecMpegTsCompatible(vcodec: String?, acodec: String?): Boolean {
            val v = vcodec.orEmpty().lowercase()
            val a = acodec.orEmpty().lowercase()
            val vOk = v.startsWith("avc") || v.startsWith("h264") || v.startsWith("hevc") || v.startsWith("hev1") || v.startsWith("mp4v")
            val aOk = a.isBlank() || a == "none" || a.startsWith("mp4a") || a.startsWith("aac") || a.startsWith("mp3")
            return vOk && aOk
        }

        /**
         * Chooses an adaptive audio chunk duration (in seconds) based on total video duration:
         * - Short videos (<=3 min): 15s for ultra-fast initial subtitles
         * - Medium videos (3-15 min): 25s balanced latency & Whisper context
         * - Long videos (15-45 min): 40s fewer chunks & better translation continuity
         * - Very long videos (>45 min): 60s efficient batching
         * - Unknown duration (<=0): 20s safe default
         */
        fun computeAdaptiveAudioChunkSec(durationSec: Double): Int {
            return when {
                durationSec <= 0.0 -> 20
                durationSec <= 180.0 -> 15
                durationSec <= 900.0 -> 25
                durationSec <= 2700.0 -> 40
                else -> 60
            }
        }

        private fun baseLangCode(raw: String): String {
            val clean = raw.trim().lowercase()
            return when {
                clean.startsWith("zh") -> clean.substringBefore('-').substringBefore('_')
                else -> clean.substringBefore('-').substringBefore('_')
            }
        }

        fun selectSubtitleStrategy(
            manualSubs: List<SubtitleTrackCandidate>,
            requestedSourceLang: String,
        ): SubtitleStrategy {
            if (manualSubs.isEmpty()) return SubtitleStrategy.UseWhisperGpu

            val enCandidates = manualSubs.filter { baseLangCode(it.lang) == "en" }
            if (enCandidates.isNotEmpty()) {
                val bestEn = enCandidates.sortedWith(
                    compareBy<SubtitleTrackCandidate> {
                        if (it.lang.equals("en", ignoreCase = true)) 0 else 1
                    }.thenBy {
                        if (it.ext.equals("srt", ignoreCase = true)) 0 else 1
                    },
                ).first()
                return SubtitleStrategy.UseDirectEnglish(bestEn)
            }

            val nonEnCandidates = manualSubs.filter {
                val base = baseLangCode(it.lang)
                base.isNotBlank() && base != "en" && base != "live_chat" && base != "danmaku"
            }
            if (nonEnCandidates.isEmpty()) return SubtitleStrategy.UseWhisperGpu

            val req = requestedSourceLang.trim().lowercase()
            val chosen = if (req.isNotBlank() && req != "auto" && req != "detect") {
                val reqBase = baseLangCode(req)
                nonEnCandidates.filter { baseLangCode(it.lang) == reqBase }
                    .minByOrNull { if (it.ext.equals("srt", ignoreCase = true)) 0 else 1 }
                    ?: nonEnCandidates.minByOrNull { if (it.ext.equals("srt", ignoreCase = true)) 0 else 1 }!!
            } else {
                nonEnCandidates.minByOrNull { if (it.ext.equals("srt", ignoreCase = true)) 0 else 1 }!!
            }
            return SubtitleStrategy.TranslateManualSubtitles(chosen, chosen.lang)
        }

        internal fun flattenCueText(text: String): String =
            text.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()

        internal fun parseGoogleTranslateBatchJson(rawJson: String): String? {
            return runCatching {
                val root = kotlinx.serialization.json.Json.parseToJsonElement(rawJson).jsonArray
                val segments = root.firstOrNull()?.jsonArray ?: return null
                buildString {
                    for (seg in segments) {
                        val piece = seg.jsonArray.firstOrNull()?.jsonPrimitive?.contentOrNull
                        if (piece != null) append(piece)
                    }
                }
            }.getOrNull()
        }

        @Volatile
        private var loggedFfmpegLdPath = false

        private fun buildFfmpegLdLibraryPath(context: Context): String {
            val dirs = LinkedHashSet<String>()
            val baseRoots = listOfNotNull(
                File(context.noBackupFilesDir, "youtubedl-android/packages"),
                File(context.filesDir, "youtubedl-android/packages"),
            )
            for (pkgRoot in baseRoots) {
                if (!pkgRoot.isDirectory) continue
                // Prioritize ffmpeg's own usr/lib where libavdevice.so.61 lives
                listOf("ffmpeg/usr/lib", "ffmpeg/lib", "python/usr/lib", "python/lib").forEach { rel ->
                    val candidate = File(pkgRoot, rel)
                    if (candidate.isDirectory) dirs.add(candidate.absolutePath)
                }
                pkgRoot.listFiles()?.forEach { pkgDir ->
                    if (pkgDir.isDirectory) {
                        val usrLib = File(pkgDir, "usr/lib")
                        if (usrLib.isDirectory) dirs.add(usrLib.absolutePath)
                        val lib = File(pkgDir, "lib")
                        if (lib.isDirectory) dirs.add(lib.absolutePath)
                    }
                }
            }
            val nativeDir = context.applicationInfo.nativeLibraryDir
            if (!nativeDir.isNullOrBlank()) {
                dirs.add(nativeDir)
            }
            return dirs.joinToString(":")
        }

        private val relaxedJson = Json { ignoreUnknownKeys = true }

        fun parseInspectedFormatsJson(jsonText: String): InspectedMediaFormats? {
            return runCatching {
                val root = relaxedJson.parseToJsonElement(jsonText).jsonObject
                val title = root["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: root["track"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val artist = listOf("artist", "creator", "uploader", "channel")
                    .firstNotNullOfOrNull { key ->
                        root[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    }
                val album = root["album"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val rawUploadDate = root["upload_date"]?.jsonPrimitive?.contentOrNull?.trim()
                val rawReleaseDate = root["release_date"]?.jsonPrimitive?.contentOrNull?.trim()
                val rawTimestamp = root["timestamp"]?.jsonPrimitive?.longOrNull
                val normalizedUploadDate = MediaDateFormatter.parseYtDlpUploadDate(
                    uploadDate = rawUploadDate,
                    releaseDate = rawReleaseDate,
                    timestampSec = rawTimestamp,
                )
                val uploadYear = normalizedUploadDate?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
                    ?: root["release_year"]?.jsonPrimitive?.intOrNull?.toString()
                val durationSec = root["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val thumbUrl = extractThumbFromRoot(root)
                val topHeaders = extractHeadersFromObj(root["http_headers"] as? JsonObject)
                val manualSubs = extractManualSubtitles(root["subtitles"] as? JsonObject)

                val formatsArr = root["formats"]?.jsonArray
                val pureAudio = ArrayList<AudioFormatOption>()
                val muxedAudio = ArrayList<AudioFormatOption>()
                val heightSet = sortedSetOf<Int>()
                val rawVideoStreams = ArrayList<RawVideoStreamMeta>()
                var frameVideoUrl: String? = null
                var frameVideoHeight = Int.MAX_VALUE

                formatsArr?.forEach { el ->
                    val f = el as? JsonObject ?: return@forEach
                    val formatId = f["format_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val ext = f["ext"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                    val protocol = f["protocol"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                    if (formatId.isBlank() || ext == "mhtml" || protocol == "mhtml") return@forEach

                    val vcodec = f["vcodec"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                    val acodec = f["acodec"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                    val height = f["height"]?.jsonPrimitive?.intOrNull ?: 0
                    val fUrl = f["url"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.startsWith("http") }

                    val hasVideo = height > 0 || (vcodec.isNotBlank() && vcodec != "none")
                    if (hasVideo && height in 144..4320) {
                        heightSet.add(height)
                        val vbrOrTbr = f["vbr"]?.jsonPrimitive?.doubleOrNull
                            ?: f["tbr"]?.jsonPrimitive?.doubleOrNull
                            ?: 0.0
                        val vSizeBytes = f["filesize"]?.jsonPrimitive?.longOrNull
                            ?: f["filesize_approx"]?.jsonPrimitive?.longOrNull
                        rawVideoStreams.add(
                            RawVideoStreamMeta(
                                height = height,
                                tbrKbps = vbrOrTbr,
                                filesizeBytes = vSizeBytes,
                            ),
                        )
                        if (fUrl != null && (frameVideoUrl == null || (height in 360..720 && height < frameVideoHeight))) {
                            frameVideoUrl = fUrl
                            frameVideoHeight = height
                        }
                    }

                    val hasAudio = acodec.isNotBlank() && acodec != "none"
                    if (!hasAudio) return@forEach

                    val abr = f["abr"]?.jsonPrimitive?.doubleOrNull
                        ?: f["tbr"]?.jsonPrimitive?.doubleOrNull
                        ?: 0.0
                    val asr = f["asr"]?.jsonPrimitive?.intOrNull ?: 0
                    val sizeBytes = f["filesize"]?.jsonPrimitive?.longOrNull
                        ?: f["filesize_approx"]?.jsonPrimitive?.longOrNull
                    val note = f["format_note"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

                    val isLossless = ext in setOf("flac", "alac", "wav", "aiff") ||
                        acodec.contains("flac") || acodec.contains("alac") || acodec.startsWith("pcm")
                    val isOpus = !isLossless && (ext == "opus" || acodec.contains("opus"))

                    val codecDisplay = when {
                        acodec.contains("flac") || ext == "flac" -> "FLAC"
                        acodec.contains("alac") -> "ALAC"
                        ext == "wav" || acodec.startsWith("pcm") -> "WAV"
                        isOpus -> "Opus"
                        acodec.startsWith("mp4a") || ext == "m4a" || acodec.contains("aac") -> "AAC (m4a)"
                        acodec.contains("mp3") || ext == "mp3" -> "MP3"
                        acodec.contains("vorbis") -> "Vorbis"
                        else -> ext.uppercase().ifBlank { acodec.uppercase() }
                    }
                    val sizeMbStr = sizeBytes?.takeIf { it > 0L }?.let {
                        String.format(Locale.US, " • %.1f MB", it / (1024.0 * 1024.0))
                    }.orEmpty()
                    val ratePart = when {
                        isLossless && asr > 0 -> "Lossless ${asr / 1000}kHz"
                        isLossless -> "Lossless"
                        abr > 0.0 -> "${abr.toInt()} kbps"
                        asr > 0 -> "${asr / 1000} kHz"
                        else -> note.ifBlank { "Standard" }
                    }
                    val suffix = if (hasVideo) " (from video)" else ""
                    val label = "$codecDisplay • $ratePart$sizeMbStr$suffix"

                    val option = AudioFormatOption(
                        formatId = formatId,
                        ext = ext.ifBlank { if (isOpus) "opus" else "m4a" },
                        acodec = acodec.ifBlank { ext },
                        abrKbps = abr,
                        asrHz = asr,
                        filesizeBytes = sizeBytes,
                        isLossless = isLossless,
                        isOpus = isOpus,
                        note = note,
                        label = label,
                    )
                    if (!hasVideo) {
                        pureAudio.add(option)
                    } else {
                        muxedAudio.add(option)
                    }
                }

                val rankedAudio = (if (pureAudio.isNotEmpty()) pureAudio else muxedAudio)
                    .sortedWith(
                        compareByDescending<AudioFormatOption> { it.isLossless }
                            .thenByDescending { it.isOpus }
                            .thenByDescending { it.abrKbps }
                            .thenByDescending { it.asrHz }
                            .thenByDescending { it.filesizeBytes ?: 0L },
                    )
                    .distinctBy { "${it.formatId}|${it.label}" }

                if (frameVideoUrl == null) {
                    frameVideoUrl = root["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
                }

                val rootHeight = root["height"]?.jsonPrimitive?.intOrNull ?: 0
                if (heightSet.isEmpty() && rootHeight in 144..4320) {
                    heightSet.add(rootHeight)
                    rawVideoStreams.add(
                        RawVideoStreamMeta(
                            height = rootHeight,
                            tbrKbps = root["tbr"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                            filesizeBytes = root["filesize"]?.jsonPrimitive?.longOrNull
                                ?: root["filesize_approx"]?.jsonPrimitive?.longOrNull,
                        ),
                    )
                }

                val videoOptions = buildAvailableVideoFormatOptions(rawVideoStreams)

                InspectedMediaFormats(
                    title = title,
                    artist = artist,
                    album = album,
                    uploadYear = uploadYear,
                    uploadDate = normalizedUploadDate,
                    durationSec = durationSec,
                    thumbnailUrl = thumbUrl,
                    videoUrlForFrame = frameVideoUrl,
                    httpHeaders = topHeaders,
                    audioFormats = rankedAudio,
                    videoHeights = heightSet.toList(),
                    videoFormatOptions = videoOptions,
                    manualSubtitles = manualSubs,
                )
            }.getOrNull()
        }

        private data class RawVideoStreamMeta(
            val height: Int,
            val tbrKbps: Double = 0.0,
            val filesizeBytes: Long? = null,
        )

        private fun formatVideoHint(stream: RawVideoStreamMeta?, includeHeight: Boolean): String? {
            if (stream == null) return null
            val parts = ArrayList<String>(2)
            if (includeHeight && stream.height > 0) {
                parts.add(if (stream.height >= 2160) "4K" else "${stream.height}p")
            }
            val sizeBytes = stream.filesizeBytes
            when {
                sizeBytes != null && sizeBytes > 0L -> {
                    parts.add(String.format(Locale.US, "~%.0f MB", sizeBytes / (1024.0 * 1024.0)))
                }
                stream.tbrKbps > 0.0 -> {
                    val mbps = stream.tbrKbps / 1000.0
                    if (mbps >= 1.0) {
                        parts.add(String.format(Locale.US, "%.1f Mbps", mbps))
                    } else {
                        parts.add("${stream.tbrKbps.toInt()} kbps")
                    }
                }
            }
            return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
        }

        private fun buildAvailableVideoFormatOptions(streams: List<RawVideoStreamMeta>): List<VideoFormatOption> {
            if (streams.isEmpty()) return emptyList()
            val maxStream = streams.maxWithOrNull(
                compareBy<RawVideoStreamMeta> { it.height }
                    .thenBy { it.tbrKbps }
                    .thenBy { it.filesizeBytes ?: 0L },
            ) ?: return emptyList()
            val maxH = maxStream.height
            val options = ArrayList<VideoFormatOption>(4)
            options.add(
                VideoFormatOption(
                    tier = VideoFormatTier.BEST,
                    actualHeight = maxH,
                    hintText = formatVideoHint(maxStream, includeHeight = true),
                ),
            )

            fun bestStreamNear(targetMaxHeight: Int, minAcceptable: Int): RawVideoStreamMeta? =
                streams.filter { it.height in minAcceptable..(targetMaxHeight + 40) }
                    .maxWithOrNull(
                        compareBy<RawVideoStreamMeta> { it.height }
                            .thenBy { it.tbrKbps }
                            .thenBy { it.filesizeBytes ?: 0L },
                    )

            if (maxH >= 1000) {
                val s1080 = bestStreamNear(1080, 960)
                options.add(
                    VideoFormatOption(
                        tier = VideoFormatTier.H1080,
                        actualHeight = s1080?.height ?: 1080,
                        hintText = formatVideoHint(s1080, includeHeight = false),
                    ),
                )
            }
            if (maxH >= 680) {
                val s720 = bestStreamNear(720, 640)
                options.add(
                    VideoFormatOption(
                        tier = VideoFormatTier.H720,
                        actualHeight = s720?.height ?: 720,
                        hintText = formatVideoHint(s720, includeHeight = false),
                    ),
                )
            }
            if (maxH >= 340) {
                val s360 = bestStreamNear(360, 300)
                options.add(
                    VideoFormatOption(
                        tier = VideoFormatTier.H360,
                        actualHeight = s360?.height ?: 360,
                        hintText = formatVideoHint(s360, includeHeight = false),
                    ),
                )
            }
            return options
        }

        fun videoFormatFallbacks(maxHeight: Int): List<String> {
            return if (maxHeight <= 0) {
                listOf(
                    "bestvideo[vcodec!^=av01]+bestaudio/bestvideo+bestaudio/best[vcodec!=none][acodec!=none]",
                    "best[vcodec!=none][acodec!=none]/18/best/worst",
                )
            } else {
                val h = maxHeight.coerceIn(360, 4320)
                listOf(
                    "bestvideo[height<=$h][vcodec!^=av01]+bestaudio/bestvideo[height<=$h]+bestaudio/best[height<=$h][vcodec!=none][acodec!=none]",
                    "best[height<=$h][vcodec!=none][acodec!=none]/18/best/worst",
                )
            }
        }

        fun extractManualSubtitles(subObj: JsonObject?): List<SubtitleTrackCandidate> {
            if (subObj == null || subObj.isEmpty()) return emptyList()
            val list = ArrayList<SubtitleTrackCandidate>()
            for ((lang, tracksEl) in subObj) {
                val cleanLang = lang.trim()
                if (cleanLang.isBlank() || cleanLang.equals("live_chat", ignoreCase = true) || cleanLang.equals("danmaku", ignoreCase = true)) continue
                val tracks = runCatching { tracksEl.jsonArray }.getOrNull() ?: continue
                val candidates = tracks.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val ext = o["ext"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                    val url = o["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
                    if (ext != "srt" && ext != "vtt") return@mapNotNull null
                    val name = o["name"]?.jsonPrimitive?.contentOrNull
                    SubtitleTrackCandidate(lang = cleanLang, ext = ext, url = url, name = name)
                }
                val preferred = candidates.minByOrNull { if (it.ext == "srt") 0 else 1 }
                if (preferred != null) {
                    list.add(preferred)
                }
            }
            return list
        }

        fun selectBestAudioFormat(formats: List<AudioFormatOption>): AudioFormatOption? {
            if (formats.isEmpty()) return null
            return formats.sortedWith(
                compareByDescending<AudioFormatOption> { it.isLossless }
                    .thenByDescending { it.isOpus }
                    .thenByDescending { it.abrKbps }
                    .thenByDescending { it.asrHz }
                    .thenByDescending { it.filesizeBytes ?: 0L },
            ).firstOrNull()
        }

        fun selectorForAudioPreference(pref: AudioQualityPreference): String {
            return when (pref) {
                AudioQualityPreference.BEST_OPUS ->
                    "bestaudio[acodec*=opus]/bestaudio[ext=opus]/bestaudio[ext=webm]/bestaudio/best"
                AudioQualityPreference.BEST_MP3 ->
                    "bestaudio[ext=mp3]/bestaudio[acodec*=mp3]/bestaudio[acodec*=opus]/bestaudio[ext=m4a]/bestaudio/best"
                AudioQualityPreference.BEST_OVERALL ->
                    "bestaudio[acodec=flac]/bestaudio[ext=flac]/bestaudio[acodec=alac]/bestaudio[ext=wav]/bestaudio[acodec*=opus]/bestaudio[ext=opus]/bestaudio[ext=m4a]/bestaudio/best"
            }
        }

        internal fun parseFlatPlaylistJson(
            rawOutput: String,
            sourcePlaylistUrl: String = "",
            maxItems: Int = 50,
        ): List<PlaylistEntry> {
            return parseFlatPlaylistWithTitle(rawOutput, sourcePlaylistUrl, maxItems).entries
        }

        internal fun parseFlatPlaylistWithTitle(
            rawOutput: String,
            sourcePlaylistUrl: String = "",
            maxItems: Int = 50,
        ): PlaylistInspectionResult {
            val trimmed = rawOutput.trim()
            if (trimmed.isEmpty()) return PlaylistInspectionResult()
            val results = ArrayList<PlaylistEntry>()
            val seenUrls = HashSet<String>()
            var playlistTitle: String? = null

            fun resolveEntryUrl(entryObj: JsonObject): String? {
                val webpage = entryObj["webpage_url"]?.jsonPrimitive?.contentOrNull?.trim()
                if (!webpage.isNullOrBlank() && webpage.startsWith("http")) return webpage
                val rawUrl = entryObj["url"]?.jsonPrimitive?.contentOrNull?.trim()
                if (!rawUrl.isNullOrBlank() && rawUrl.startsWith("http")) return rawUrl
                val id = (rawUrl ?: entryObj["id"]?.jsonPrimitive?.contentOrNull?.trim()).orEmpty()
                if (id.isBlank()) return null
                val ieKey = (entryObj["ie_key"] ?: entryObj["extractor_key"])
                    ?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                val lowerSrc = sourcePlaylistUrl.lowercase()
                return when {
                    ieKey.contains("youtube") || lowerSrc.contains("youtube.com") || lowerSrc.contains("youtu.be") -> {
                        if (lowerSrc.contains("music.youtube.com")) "https://music.youtube.com/watch?v=$id"
                        else "https://www.youtube.com/watch?v=$id"
                    }
                    else -> null
                }
            }

            fun collectFromObj(obj: JsonObject) {
                val entriesArr = runCatching { obj["entries"]?.jsonArray }.getOrNull()
                if (entriesArr != null) {
                    if (playlistTitle == null) {
                        playlistTitle = (obj["title"] ?: obj["playlist_title"] ?: obj["album"])
                            ?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    }
                    for (el in entriesArr) {
                        if (results.size >= maxItems) break
                        val child = el as? JsonObject ?: continue
                        if (child.containsKey("entries")) {
                            collectFromObj(child)
                            continue
                        }
                        val entryUrl = resolveEntryUrl(child) ?: continue
                        if (seenUrls.add(entryUrl)) {
                            val title = child["title"]?.jsonPrimitive?.contentOrNull?.trim()
                                ?.takeIf { it.isNotBlank() && it != "[Private video]" && it != "[Deleted video]" }
                            results.add(PlaylistEntry(url = entryUrl, title = title))
                        }
                    }
                    return
                }
                if (playlistTitle == null) {
                    playlistTitle = obj["playlist_title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                }
                val entryUrl = resolveEntryUrl(obj) ?: return
                if (seenUrls.add(entryUrl) && results.size < maxItems) {
                    val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    results.add(PlaylistEntry(url = entryUrl, title = title))
                }
            }

            // Support pretty-printed or single-line -J JSON first, then fall back to newline-delimited -j entries
            val wholeDoc = runCatching { Json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            if (wholeDoc != null) {
                collectFromObj(wholeDoc)
                return PlaylistInspectionResult(title = playlistTitle, entries = results.take(maxItems))
            }

            val jsonLines = trimmed.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("{") && it.endsWith("}") }
                .toList()
            for (line in jsonLines) {
                if (results.size >= maxItems) break
                val parsedObj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                collectFromObj(parsedObj)
            }
            return PlaylistInspectionResult(title = playlistTitle, entries = results.take(maxItems))
        }

        fun buildFlacPictureBlockBase64(jpegBytes: ByteArray, width: Int, height: Int): String {
            val mime = "image/jpeg".toByteArray(Charsets.US_ASCII)
            val capacity = 32 + mime.size + jpegBytes.size
            val buf = ByteBuffer.allocate(capacity)
            buf.putInt(3) // Picture type 3 = Cover (front)
            buf.putInt(mime.size)
            buf.put(mime)
            buf.putInt(0) // Description length
            buf.putInt(width.coerceAtLeast(0))
            buf.putInt(height.coerceAtLeast(0))
            buf.putInt(24) // Color depth
            buf.putInt(0) // Colors used
            buf.putInt(jpegBytes.size)
            buf.put(jpegBytes)
            return Base64.getEncoder().encodeToString(buf.array())
        }

        fun buildFfmetadataContent(
            title: String?,
            artist: String?,
            album: String?,
            year: String?,
            comment: String?,
            pictureBlockB64: String? = null,
        ): String {
            fun esc(raw: String): String = buildString {
                raw.forEach { ch ->
                    when (ch) {
                        '\\', '=', ';', '#', '\n' -> {
                            append('\\')
                            append(ch)
                        }
                        '\r' -> Unit
                        else -> append(ch)
                    }
                }
            }
            return buildString {
                append(";FFMETADATA1\n")
                title?.takeIf { it.isNotBlank() }?.let { append("title=").append(esc(it)).append('\n') }
                artist?.takeIf { it.isNotBlank() }?.let { append("artist=").append(esc(it)).append('\n') }
                album?.takeIf { it.isNotBlank() }?.let { append("album=").append(esc(it)).append('\n') }
                year?.takeIf { it.isNotBlank() }?.let { append("date=").append(esc(it)).append('\n') }
                comment?.takeIf { it.isNotBlank() }?.let { append("comment=").append(esc(it)).append('\n') }
                if (!pictureBlockB64.isNullOrBlank()) {
                    append("\n[STREAM]\n")
                    append("METADATA_BLOCK_PICTURE=").append(pictureBlockB64).append('\n')
                }
            }
        }

        private fun extractThumbFromRoot(root: JsonObject): String? {
            val direct = root["thumbnail"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            if (direct != null) return direct
            val list = runCatching { root["thumbnails"]?.jsonArray }.getOrNull() ?: return null
            for (i in list.size - 1 downTo 0) {
                val obj = list[i] as? JsonObject ?: continue
                val candidate = obj["url"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                if (candidate != null) return candidate
            }
            return null
        }

        private fun extractHeadersFromObj(obj: JsonObject?): Map<String, String> {
            if (obj == null) return emptyMap()
            val map = LinkedHashMap<String, String>()
            for ((k, v) in obj) {
                val valStr = v.jsonPrimitive.contentOrNull
                if (!valStr.isNullOrBlank()) {
                    map[k] = valStr
                }
            }
            return map
        }

        private fun buildFfmpegProcessBuilder(
            context: Context,
            args: List<String>,
            redirectErrorStream: Boolean,
        ): ProcessBuilder {
            com.subcolab.android.SubcolabApp.ensureDownloadEnginesInitializedBlocking(context)
            val nativeDir = context.applicationInfo.nativeLibraryDir
            val ffmpegBin = File(nativeDir, "libffmpeg.so")
            if (!ffmpegBin.exists() || !ffmpegBin.canExecute()) {
                throw IllegalStateException("libffmpeg.so binary unavailable.")
            }
            val cmd = ArrayList<String>(args.size + 1)
            cmd.add(ffmpegBin.absolutePath)
            cmd.addAll(args)
            val pb = ProcessBuilder(cmd).redirectErrorStream(redirectErrorStream)
            val env = pb.environment()
            val extraLd = buildFfmpegLdLibraryPath(context)
            val prevLd = env["LD_LIBRARY_PATH"]
            val finalLd = when {
                extraLd.isBlank() -> prevLd.orEmpty()
                prevLd.isNullOrBlank() -> extraLd
                else -> "$extraLd:$prevLd"
            }
            if (finalLd.isNotBlank()) {
                env["LD_LIBRARY_PATH"] = finalLd
            }
            if (!loggedFfmpegLdPath) {
                loggedFfmpegLdPath = true
                AppLogger.i(TAG, "libffmpeg.so LD_LIBRARY_PATH=$finalLd")
            }
            return pb
        }

        internal fun startFfmpegProcess(context: Context, args: List<String>): Process =
            buildFfmpegProcessBuilder(context, args, redirectErrorStream = true).start()

        internal fun startFfmpegProcessSeparateStreams(context: Context, args: List<String>): Process =
            buildFfmpegProcessBuilder(context, args, redirectErrorStream = false).start()

        internal suspend fun runFfmpegCancellable(context: Context, args: List<String>): Int =
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val proc = startFfmpegProcess(context, args)
                val job = currentCoroutineContext()[Job]
                val cancelHandle = job?.invokeOnCompletion { cause ->
                    if (cause != null) {
                        runCatching { proc.destroyForcibly() }
                    }
                }
                try {
                    proc.inputStream.bufferedReader().readText()
                    val code = proc.waitFor()
                    currentCoroutineContext().ensureActive()
                    code
                } finally {
                    cancelHandle?.dispose()
                    if (proc.isAlive) {
                        runCatching { proc.destroyForcibly() }
                    }
                }
            }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val processSeq = AtomicLong(0L)
    private val activeYtdlpIdsByKey = ConcurrentHashMap<String, MutableSet<String>>()
    private val activeNativeProcsByKey = ConcurrentHashMap<String, MutableSet<Process>>()

    private fun registerNativeProcess(logicalKey: String, proc: Process) {
        activeNativeProcsByKey.computeIfAbsent(logicalKey) { ConcurrentHashMap.newKeySet() }.add(proc)
    }

    private fun unregisterNativeProcess(logicalKey: String, proc: Process) {
        activeNativeProcsByKey[logicalKey]?.remove(proc)
    }

    private suspend fun executeYtDlpCancellable(
        req: YoutubeDLRequest,
        logicalProcessId: String?,
        onProgress: ((Float, Long, String) -> Unit)? = null,
    ): YoutubeDLResponse {
        currentCoroutineContext().ensureActive()
        appContext?.let { com.subcolab.android.SubcolabApp.ensureDownloadEnginesInitializedBlocking(it) }
        val key = logicalProcessId?.takeIf { it.isNotBlank() } ?: "ytdlp"
        val actualId = "${key}_${processSeq.incrementAndGet()}"
        val activeSet = activeYtdlpIdsByKey.computeIfAbsent(key) { ConcurrentHashMap.newKeySet() }
        activeSet.add(actualId)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { YoutubeDL.getInstance().destroyProcessById(actualId) }
            }
        }
        try {
            val response = if (onProgress != null) {
                YoutubeDL.getInstance().execute(req, actualId) { progress, etaInSeconds, line ->
                    onProgress(progress, etaInSeconds, line)
                }
            } else {
                YoutubeDL.getInstance().execute(req, actualId, null)
            }
            currentCoroutineContext().ensureActive()
            return response
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("yt-dlp process $actualId cancelled", t)
            }
            throw t
        } finally {
            cancelHandle?.dispose()
            activeSet.remove(actualId)
            if (!currentCoroutineContext().isActive) {
                runCatching { YoutubeDL.getInstance().destroyProcessById(actualId) }
            }
        }
    }

    private data class ResolvedAudioClipInfo(
        val url: String,
        val ext: String,
        val durationSec: Double,
        val httpHeaders: Map<String, String>,
    )

    private suspend fun runTrackedFfmpegClip(
        context: Context,
        processId: String,
        args: List<String>,
        targetDurationSec: Double,
        onTransferProgress: ((YtDlpTransferProgress) -> Unit)?,
        onProgress: (Float, String) -> Unit,
    ): Pair<Int, String> {
        currentCoroutineContext().ensureActive()
        val proc = startFfmpegProcess(context, args)
        registerNativeProcess(processId, proc)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { proc.destroyForcibly() }
            }
        }
        val startMs = System.currentTimeMillis()
        var acc = FfmpegProgressAccumulator()
        val outputTail = ArrayList<String>(24)
        try {
            proc.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { raw ->
                    if (!currentCoroutineContext().isActive) {
                        runCatching { proc.destroyForcibly() }
                        return@forEach
                    }
                    val trimmed = raw.trim()
                    if (trimmed.isEmpty()) return@forEach
                    val (nextAcc, tp) = parseFfmpegProgressLine(
                        line = trimmed,
                        current = acc,
                        targetDurationSec = targetDurationSec,
                        elapsedWallMs = System.currentTimeMillis() - startMs,
                    )
                    acc = nextAcc
                    if (tp != null) {
                        onProgress(tp.percent.toFloat(), trimmed)
                        onTransferProgress?.invoke(tp)
                    } else if (!trimmed.startsWith("frame=") &&
                        !trimmed.startsWith("fps=") &&
                        !trimmed.startsWith("stream_") &&
                        !trimmed.startsWith("bitrate=") &&
                        !trimmed.startsWith("total_size=") &&
                        !trimmed.startsWith("out_time") &&
                        !trimmed.startsWith("dup_frames=") &&
                        !trimmed.startsWith("drop_frames=") &&
                        !trimmed.startsWith("speed=")
                    ) {
                        synchronized(outputTail) {
                            outputTail.add(trimmed)
                            if (outputTail.size > 24) outputTail.removeAt(0)
                        }
                    }
                }
            }
            val rc = proc.waitFor()
            currentCoroutineContext().ensureActive()
            val tailStr = synchronized(outputTail) { outputTail.joinToString("\n") }
            return rc to tailStr
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("ffmpeg clip process cancelled", t)
            }
            throw t
        } finally {
            cancelHandle?.dispose()
            unregisterNativeProcess(processId, proc)
            if (proc.isAlive) {
                runCatching { proc.destroyForcibly() }
            }
        }
    }

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return Dns.SYSTEM.lookup(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
        }
    }

    private val proxyHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .protocols(listOf(Protocol.HTTP_1_1, Protocol.HTTP_2))
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // Fast 5s HTTP probe client so dead/throttled CDN URLs fail quickly instead of stalling 35s
    private val probeHttpClient: OkHttpClient = proxyHttpClient.newBuilder()
        .retryOnConnectionFailure(false)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun updateYtDlpIfDue(
        context: Context,
        onUpdateCheckTriggered: () -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREF_YTDLP, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_UPDATE_MS, 0L) < UPDATE_INTERVAL_MS) return@withContext
        if (now - lastFailedUpdateAttemptMs < FAILED_RETRY_COOLDOWN_MS) return@withContext

        ytdlUpdateMutex.withLock {
            val checkNow = System.currentTimeMillis()
            if (checkNow - prefs.getLong(KEY_LAST_UPDATE_MS, 0L) < UPDATE_INTERVAL_MS) return@withLock
            if (checkNow - lastFailedUpdateAttemptMs < FAILED_RETRY_COOLDOWN_MS) return@withLock

            runCatching { onUpdateCheckTriggered() }
            com.subcolab.android.SubcolabApp.ensureDownloadEnginesInitializedBlocking(context)

            val updated = runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
            }.recoverCatching {
                YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._NIGHTLY)
            }.onFailure { err ->
                lastFailedUpdateAttemptMs = System.currentTimeMillis()
                AppLogger.w(TAG, "yt-dlp auto-update failed (will retry later): ${err.message}", err)
            }.getOrNull()

            if (updated != null) {
                lastFailedUpdateAttemptMs = 0L
                prefs.edit().putLong(KEY_LAST_UPDATE_MS, System.currentTimeMillis()).apply()
                AppLogger.i(TAG, "yt-dlp auto-updated: $updated")
            }
        }
    }

    private suspend fun waitForAnyPendingUpdate() {
        // Never block an active share/playback job waiting on a slow GitHub yt-dlp binary check
        withTimeoutOrNull(1_500L) {
            ytdlUpdateMutex.withLock { }
        }
    }

    fun isYouTubeUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("youtube.com") || lower.contains("youtu.be")
    }

    /**
     * Quick metadata title fetch so folder names in Downloads/SUBCOLAB/<shortTitle>/ are clean.
     */
    suspend fun fetchTitleHint(url: String, cookiesFile: File?): String? = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        val isYt = isYouTubeUrl(url)
        try {
            currentCoroutineContext().ensureActive()
            val req = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                addOption("--print", "%(title).120s")
                addOption("--socket-timeout", "10")
                addOption("--force-ipv4")
                if (!isYt) {
                    addOption("--geo-bypass")
                    addOption("--user-agent", DESKTOP_USER_AGENT)
                }
                if (cookiesArg != null) addOption("--cookies", cookiesArg)
            }
            val out = executeYtDlpCancellable(req, "fetch_title").out
            out.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private data class ResolveAttempt(
        val client: String,
        val forceIpv4: Boolean,
        val desktopUa: Boolean,
        val fmt: String,
    )

    /**
     * Resolves direct video (+ optional separate audio) stream URLs, headers, title, and duration in one fast JSON call.
     */
    suspend fun resolveStreamInfo(
        url: String,
        cookiesFile: File?,
        maxHeight: Int = 720,
        processId: String = "resolve_stream",
        clientsOverride: List<String>? = null,
    ): ResolvedStreamInfo? = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        val isYt = isYouTubeUrl(url)
        val primaryFmt = if (maxHeight <= 0) {
            "bestvideo[vcodec!^=av01]+bestaudio/bestvideo+bestaudio/best[vcodec!=none][acodec!=none]/18/best"
        } else {
            val h = maxHeight.coerceIn(360, 4320)
            "bestvideo[height<=$h][vcodec!^=av01]+bestaudio/" +
                "bestvideo[height<=$h]+bestaudio/" +
                "best[height<=$h][vcodec!=none][acodec!=none]/18/best"
        }
        val secondaryNonYtFmt = if (maxHeight <= 0) {
            "bestvideo+bestaudio/best"
        } else {
            val h = maxHeight.coerceIn(360, 4320)
            "bestvideo[height<=$h]+bestaudio/best[height<=$h]/best"
        }
        val attempts = if (isYt) {
            (clientsOverride?.ifEmpty { null } ?: FAST_CLIENTS)
                .map { ResolveAttempt(client = it, forceIpv4 = true, desktopUa = false, fmt = primaryFmt) }
        } else {
            listOf(
                ResolveAttempt(client = "default", forceIpv4 = true, desktopUa = false, fmt = primaryFmt),
                ResolveAttempt(client = "default", forceIpv4 = false, desktopUa = true, fmt = secondaryNonYtFmt),
            )
        }

        var fallbackResolved: ResolvedStreamInfo? = null
        for (attempt in attempts) {
            currentCoroutineContext().ensureActive()
            val resolved = runCatching {
                val req = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("-J")
                    addOption("--socket-timeout", "10")
                    if (attempt.forceIpv4) addOption("--force-ipv4")
                    if (!isYt) addOption("--geo-bypass")
                    if (attempt.desktopUa) addOption("--user-agent", DESKTOP_USER_AGENT)
                    addOption("-f", attempt.fmt)
                    if (attempt.client != "default") {
                        addOption("--extractor-args", "youtube:player_client=${attempt.client}")
                    }
                    if (cookiesArg != null) addOption("--cookies", cookiesArg)
                }
                val rawOut = executeYtDlpCancellable(req, processId).out
                val jsonLine = rawOut.lineSequence()
                    .map { it.trim() }
                    .lastOrNull { it.startsWith("{") && it.endsWith("}") }
                    ?: return@runCatching null
                parseResolvedJson(jsonLine, attempt.client)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                AppLogger.w(TAG, "resolveStreamInfo(${attempt.client}, ipv4=${attempt.forceIpv4}, ua=${attempt.desktopUa}) failed: ${err.message}")
            }.getOrNull()

            currentCoroutineContext().ensureActive()
            if (resolved != null) {
                if (fallbackResolved == null) fallbackResolved = resolved
                val videoCode = probeStreamUrlCode(resolved.videoUrl, resolved.httpHeaders)
                val videoOk = videoCode in 200..299 || videoCode == 304
                val audioCode = resolved.audioUrl?.let { probeStreamUrlCode(it, resolved.httpHeaders) } ?: 200
                val audioOk = audioCode in 200..299 || audioCode == 304
                if (videoOk && audioOk) {
                    AppLogger.i(
                        TAG,
                        "Resolved stream (client=${attempt.client}, dur=${resolved.durationSec.toInt()}s, split=${resolved.audioUrl != null}, mpegts=${resolved.canUseMpegTs}, http=$videoCode/$audioCode)",
                    )
                    return@withContext resolved
                }
                AppLogger.w(
                    TAG,
                    "Resolved URL from client=${attempt.client} returned HTTP v=$videoCode a=$audioCode; trying next client...",
                )
            }
        }
        fallbackResolved
    }

    private suspend fun resolveAudioClipStream(
        url: String,
        cookiesFile: File?,
        formatSelector: String,
        processId: String,
        clientsOverride: List<String>? = null,
    ): ResolvedAudioClipInfo? = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        val isYt = isYouTubeUrl(url)
        val attempts = if (isYt) {
            (clientsOverride?.ifEmpty { null } ?: FAST_CLIENTS)
                .map { ResolveAttempt(client = it, forceIpv4 = true, desktopUa = false, fmt = formatSelector) }
        } else {
            listOf(
                ResolveAttempt(client = "default", forceIpv4 = true, desktopUa = false, fmt = formatSelector),
                ResolveAttempt(client = "default", forceIpv4 = false, desktopUa = true, fmt = "bestaudio/best"),
            )
        }

        var fallback: ResolvedAudioClipInfo? = null
        for (attempt in attempts) {
            currentCoroutineContext().ensureActive()
            val resolved = runCatching {
                val req = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("-J")
                    addOption("--socket-timeout", "10")
                    if (attempt.forceIpv4) addOption("--force-ipv4")
                    if (!isYt) addOption("--geo-bypass")
                    if (attempt.desktopUa) addOption("--user-agent", DESKTOP_USER_AGENT)
                    addOption("-f", attempt.fmt)
                    if (attempt.client != "default") {
                        addOption("--extractor-args", "youtube:player_client=${attempt.client}")
                    }
                    if (cookiesArg != null) addOption("--cookies", cookiesArg)
                }
                val rawOut = executeYtDlpCancellable(req, processId).out
                val jsonLine = rawOut.lineSequence()
                    .map { it.trim() }
                    .lastOrNull { it.startsWith("{") && it.endsWith("}") }
                    ?: return@runCatching null
                parseResolvedAudioClipJson(jsonLine)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                AppLogger.w(TAG, "resolveAudioClipStream(${attempt.client}) failed: ${err.message}")
            }.getOrNull()

            currentCoroutineContext().ensureActive()
            if (resolved != null) {
                if (fallback == null) fallback = resolved
                val code = probeStreamUrlCode(resolved.url, resolved.httpHeaders)
                if (code in 200..299 || code == 304) {
                    AppLogger.i(TAG, "Resolved audio clip stream (client=${attempt.client}, ext=${resolved.ext}, dur=${resolved.durationSec.toInt()}s, http=$code)")
                    return@withContext resolved
                }
                AppLogger.w(TAG, "Resolved audio clip URL from client=${attempt.client} returned HTTP $code; trying next client...")
            }
        }
        fallback
    }

    private fun parseResolvedAudioClipJson(jsonText: String): ResolvedAudioClipInfo? {
        val root = json.parseToJsonElement(jsonText).jsonObject
        val durationSec = root["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val topHeaders = extractHeaders(root["http_headers"] as? JsonObject)

        val reqFormats = root["requested_formats"]?.jsonArray?.mapNotNull { it as? JsonObject }
        val chosenFmt = if (!reqFormats.isNullOrEmpty()) {
            reqFormats.firstOrNull {
                val a = it["acodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val v = it["vcodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
                a.isNotBlank() && a != "none" && (v.isBlank() || v == "none")
            } ?: reqFormats.firstOrNull {
                val a = it["acodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
                a.isNotBlank() && a != "none"
            } ?: reqFormats.first()
        } else {
            root
        }

        val streamUrl = chosenFmt["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
            ?: return null
        val ext = chosenFmt["ext"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
            ?.takeIf { it.isNotBlank() } ?: "m4a"
        val mergedHeaders = LinkedHashMap<String, String>(topHeaders)
        mergedHeaders.putAll(extractHeaders(chosenFmt["http_headers"] as? JsonObject))
        return ResolvedAudioClipInfo(
            url = streamUrl,
            ext = ext,
            durationSec = durationSec,
            httpHeaders = mergedHeaders,
        )
    }

    fun isResolvedStreamReachable(streamInfo: ResolvedStreamInfo): Boolean {
        val videoCode = probeStreamUrlCode(streamInfo.videoUrl, streamInfo.httpHeaders)
        val videoOk = videoCode in 200..299 || videoCode == 304
        if (!videoOk) return false
        val audioCode = streamInfo.audioUrl?.let { probeStreamUrlCode(it, streamInfo.httpHeaders) } ?: 200
        return audioCode in 200..299 || audioCode == 304
    }

    private fun probeStreamUrlCode(url: String, headers: Map<String, String>): Int {
        return runCatching {
            val builder = Request.Builder().url(url).get()
            headers.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true) &&
                    !k.equals("Range", ignoreCase = true) &&
                    !k.equals("Content-Length", ignoreCase = true) &&
                    !k.equals("Accept-Encoding", ignoreCase = true)
                ) {
                    builder.header(k, v)
                }
            }
            if (!url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                builder.header("Range", "bytes=0-0")
            }
            builder.header("Accept-Encoding", "identity")
            probeHttpClient.newCall(builder.build()).execute().use { it.code }
        }.getOrDefault(0)
    }

    suspend fun downloadTextUrl(url: String, headers: Map<String, String> = emptyMap()): String? = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder().url(url).get()
            headers.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true) &&
                    !k.equals("Content-Length", ignoreCase = true) &&
                    !k.equals("Accept-Encoding", ignoreCase = true)
                ) {
                    builder.header(k, v)
                }
            }
            if (!headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
                builder.header("User-Agent", DESKTOP_USER_AGENT)
            }
            proxyHttpClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    suspend fun translateCuesToEnglish(
        cues: List<SubtitleCue>,
        sourceLang: String,
    ): List<SubtitleCue>? = withContext(Dispatchers.IO) {
        if (cues.isEmpty()) return@withContext null
        val sl = baseLangCode(sourceLang).takeIf { it.isNotBlank() && it != "auto" } ?: "auto"
        val outCues = ArrayList<SubtitleCue>(cues.size)
        val batchSize = 15

        for (startIdx in cues.indices step batchSize) {
            currentCoroutineContext().ensureActive()
            val batch = cues.subList(startIdx, minOf(startIdx + batchSize, cues.size))
            val lines = batch.map { flattenCueText(it.text) }
            val joined = lines.joinToString("\n")
            val translatedBlock = fetchGoogleTranslateText(joined, sl) ?: return@withContext null
            val translatedLines = translatedBlock.split('\n').map { it.trim() }

            if (translatedLines.size == batch.size) {
                for (i in batch.indices) {
                    val text = translatedLines[i].ifBlank { lines[i] }
                    outCues.add(batch[i].copy(index = outCues.size + 1, text = text))
                }
            } else {
                // Fallback 1-by-1 only for this mismatched batch to guarantee exact timestamp alignment
                for (i in batch.indices) {
                    currentCoroutineContext().ensureActive()
                    val single = fetchGoogleTranslateText(lines[i], sl) ?: return@withContext null
                    outCues.add(batch[i].copy(index = outCues.size + 1, text = single.trim().ifBlank { lines[i] }))
                }
            }
        }
        outCues
    }

    private fun fetchGoogleTranslateText(queryText: String, sourceLang: String): String? {
        if (queryText.isBlank()) return ""
        return runCatching {
            val encoded = URLEncoder.encode(queryText, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sourceLang&tl=en&dt=t&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            proxyHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                parseGoogleTranslateBatchJson(body)
            }
        }.getOrNull()
    }

    private fun parseResolvedJson(jsonText: String, clientUsed: String): ResolvedStreamInfo? {
        val root = json.parseToJsonElement(jsonText).jsonObject
        val title = root["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val durationSec = root["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val topHeaders = extractHeaders(root["http_headers"] as? JsonObject)
        // Strictly read creator-uploaded `subtitles` only; ignore `automatic_captions`
        val manualSubs = extractManualSubtitles(root["subtitles"] as? JsonObject)
        val thumbnailUrl = extractThumbnailUrl(root)

        val reqFormats = root["requested_formats"]?.jsonArray
        if (reqFormats != null && reqFormats.isNotEmpty()) {
            val formats = reqFormats.mapNotNull { it as? JsonObject }
            val videoFmt = formats.firstOrNull {
                val v = it["vcodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
                v.isNotBlank() && v != "none"
            } ?: formats.firstOrNull()
            val audioFmt = formats.firstOrNull {
                val a = it["acodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val v = it["vcodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
                a.isNotBlank() && a != "none" && (v.isBlank() || v == "none")
            } ?: formats.getOrNull(1)

            val vUrl = videoFmt?.get("url")?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
                ?: return null
            val aUrl = audioFmt?.get("url")?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
            val vCodec = videoFmt["vcodec"]?.jsonPrimitive?.contentOrNull
            val aCodec = audioFmt?.get("acodec")?.jsonPrimitive?.contentOrNull
            val mergedHeaders = LinkedHashMap<String, String>(topHeaders)
            mergedHeaders.putAll(extractHeaders(videoFmt["http_headers"] as? JsonObject))

            return ResolvedStreamInfo(
                title = title,
                durationSec = durationSec,
                videoUrl = vUrl,
                audioUrl = aUrl,
                httpHeaders = mergedHeaders,
                canUseMpegTs = isCodecMpegTsCompatible(vCodec, aCodec),
                clientUsed = clientUsed,
                manualSubtitles = manualSubs,
                thumbnailUrl = thumbnailUrl,
            )
        }

        val singleUrl = root["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
            ?: return null
        val vCodec = root["vcodec"]?.jsonPrimitive?.contentOrNull
        val aCodec = root["acodec"]?.jsonPrimitive?.contentOrNull
        return ResolvedStreamInfo(
            title = title,
            durationSec = durationSec,
            videoUrl = singleUrl,
            audioUrl = null,
            httpHeaders = topHeaders,
            canUseMpegTs = isCodecMpegTsCompatible(vCodec, aCodec),
            clientUsed = clientUsed,
            manualSubtitles = manualSubs,
            thumbnailUrl = thumbnailUrl,
        )
    }

    private fun extractThumbnailUrl(root: JsonObject): String? {
        val direct = root["thumbnail"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (direct != null) return direct
        val list = runCatching { root["thumbnails"]?.jsonArray }.getOrNull() ?: return null
        for (i in list.size - 1 downTo 0) {
            val obj = list[i] as? JsonObject ?: continue
            val candidate = obj["url"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            if (candidate != null) return candidate
        }
        return null
    }

    // Deleted instance extractManualSubtitles (now on Companion)

    private fun extractHeaders(obj: JsonObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for ((k, v) in obj) {
            val valStr = v.jsonPrimitive.contentOrNull
            if (!valStr.isNullOrBlank()) {
                map[k] = valStr
            }
        }
        return map
    }

    /**
     * Creates a local HTTP/1.1 loopback proxy backed by Android OkHttp (Conscrypt TLS, HTTP/2, IPv4-first DNS,
     * full header forwarding, byte Range support, and HLS M3U8 URI rewriting) so libmpv and libffmpeg.so
     * can live-stream remote URLs smoothly without native OpenSSL/CA cert issues.
     */
    fun createLoopbackProxy(headers: Map<String, String>): LoopbackMediaProxy = LoopbackMediaProxy(headers)

    inner class LoopbackMediaProxy(
        private val headers: Map<String, String>,
    ) : Closeable {
        private val serverSocket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newCachedThreadPool()
        private val activeCalls = Collections.synchronizedSet(HashSet<Call>())
        @Volatile
        private var closed = false

        val port: Int = serverSocket.localPort

        init {
            executor.submit {
                while (!closed && !serverSocket.isClosed) {
                    val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                    executor.submit { handleClient(client) }
                }
            }
        }

        fun proxiedUrl(remoteUrl: String): String {
            return "http://127.0.0.1:$port/proxy?u=${URLEncoder.encode(remoteUrl, "UTF-8")}"
        }

        private fun handleClient(socket: Socket) {
            socket.use { sock ->
                runCatching {
                    sock.soTimeout = 35_000
                    val input = BufferedInputStream(sock.getInputStream())
                    val out = sock.getOutputStream()

                    val reqLines = readHttpHeaderLines(input)
                    if (reqLines.isEmpty()) return@runCatching
                    val requestParts = reqLines[0].split(' ')
                    if (requestParts.size < 2) return@runCatching
                    val method = requestParts[0].uppercase()
                    val rawPath = requestParts[1]
                    val targetUrl = extractQueryParam(rawPath, "u")
                    if (targetUrl.isNullOrBlank() || !targetUrl.startsWith("http")) {
                        out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        return@runCatching
                    }

                    var rangeHeader: String? = null
                    for (i in 1 until reqLines.size) {
                        val line = reqLines[i]
                        val colon = line.indexOf(':')
                        if (colon > 0) {
                            val name = line.substring(0, colon).trim()
                            if (name.equals("Range", ignoreCase = true)) {
                                rangeHeader = line.substring(colon + 1).trim()
                            }
                        }
                    }

                    val reqBuilder = Request.Builder().url(targetUrl)
                    if (method == "HEAD") reqBuilder.head() else reqBuilder.get()
                    headers.forEach { (k, v) ->
                        if (!k.equals("Host", ignoreCase = true) &&
                            !k.equals("Connection", ignoreCase = true) &&
                            !k.equals("Content-Length", ignoreCase = true) &&
                            !k.equals("Accept-Encoding", ignoreCase = true) &&
                            !k.equals("Range", ignoreCase = true)
                        ) {
                            reqBuilder.header(k, v)
                        }
                    }
                    reqBuilder.header("Accept-Encoding", "identity")
                    if (!rangeHeader.isNullOrBlank()) {
                        reqBuilder.header("Range", rangeHeader)
                    }

                    val call = proxyHttpClient.newCall(reqBuilder.build())
                    activeCalls.add(call)
                    try {
                        call.execute().use { resp ->
                            val cType = resp.header("Content-Type").orEmpty()
                            val finalUrl = resp.request.url.toString()
                            val isM3u8 = finalUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
                                cType.contains("mpegurl", ignoreCase = true)

                            if (resp.isSuccessful && isM3u8) {
                                val rawText = resp.body?.string().orEmpty()
                                val rewritten = rewriteM3u8Playlist(rawText, finalUrl).toByteArray(Charsets.UTF_8)
                                val respHeader = buildString {
                                    append("HTTP/1.1 200 OK\r\n")
                                    append("Content-Type: application/vnd.apple.mpegurl\r\n")
                                    append("Content-Length: ").append(rewritten.size).append("\r\n")
                                    append("Connection: close\r\n\r\n")
                                }.toByteArray(Charsets.ISO_8859_1)
                                out.write(respHeader)
                                if (method != "HEAD") {
                                    out.write(rewritten)
                                }
                                out.flush()
                                return@use
                            }

                            val respHeader = buildString {
                                append("HTTP/1.1 ").append(resp.code).append(' ')
                                    .append(resp.message.ifBlank { if (resp.code == 206) "Partial Content" else "OK" })
                                    .append("\r\n")
                                if (cType.isNotBlank()) append("Content-Type: ").append(cType).append("\r\n")
                                val contentLen = resp.body?.contentLength() ?: -1L
                                if (contentLen >= 0L) append("Content-Length: ").append(contentLen).append("\r\n")
                                resp.header("Content-Range")?.let { cr ->
                                    append("Content-Range: ").append(cr).append("\r\n")
                                }
                                val acceptRanges = resp.header("Accept-Ranges")
                                    ?: if (resp.code == 206) "bytes" else null
                                if (!acceptRanges.isNullOrBlank()) {
                                    append("Accept-Ranges: ").append(acceptRanges).append("\r\n")
                                }
                                append("Connection: close\r\n\r\n")
                            }.toByteArray(Charsets.ISO_8859_1)
                            out.write(respHeader)

                            if (method != "HEAD") {
                                resp.body?.byteStream()?.use { stream ->
                                    val buf = ByteArray(32 * 1024)
                                    while (!closed) {
                                        val n = stream.read(buf)
                                        if (n < 0) break
                                        if (n > 0) out.write(buf, 0, n)
                                    }
                                }
                            }
                            out.flush()
                        }
                    } finally {
                        activeCalls.remove(call)
                        runCatching { call.cancel() }
                    }
                }
            }
        }

        private fun readHttpHeaderLines(input: BufferedInputStream): List<String> {
            val bytes = ByteArrayOutputStream()
            var prev3 = -1
            var prev2 = -1
            var prev1 = -1
            while (bytes.size() < 32 * 1024) {
                val b = input.read()
                if (b < 0) break
                bytes.write(b)
                if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
                prev3 = prev2
                prev2 = prev1
                prev1 = b
            }
            val raw = bytes.toString("ISO-8859-1")
            return raw.split("\r\n").filter { it.isNotEmpty() }
        }

        private fun extractQueryParam(pathAndQuery: String, key: String): String? {
            val query = pathAndQuery.substringAfter('?', "")
            if (query.isEmpty()) return null
            for (pair in query.split('&')) {
                val k = pair.substringBefore('=')
                if (k == key) {
                    val v = pair.substringAfter('=', "")
                    return runCatching { URLDecoder.decode(v, "UTF-8") }.getOrNull()
                }
            }
            return null
        }

        private fun rewriteM3u8Playlist(content: String, baseUrl: String): String {
            val baseUri = runCatching { URI(baseUrl) }.getOrNull() ?: return content
            val uriAttrRegex = Regex("""URI="([^"]+)"""")
            return content.lineSequence().joinToString("\n") { line ->
                val trimmed = line.trim()
                when {
                    trimmed.isEmpty() -> line
                    trimmed.startsWith("#") -> uriAttrRegex.replace(line) { m ->
                        val resolved = runCatching { baseUri.resolve(m.groupValues[1]).toString() }
                            .getOrNull()
                        if (resolved != null && resolved.startsWith("http")) {
                            """URI="${proxiedUrl(resolved)}""""
                        } else {
                            m.value
                        }
                    }
                    else -> {
                        val resolved = runCatching { baseUri.resolve(trimmed).toString() }.getOrNull()
                        if (resolved != null && resolved.startsWith("http")) proxiedUrl(resolved) else line
                    }
                }
            }
        }

        override fun close() {
            closed = true
            synchronized(activeCalls) {
                activeCalls.forEach { runCatching { it.cancel() } }
                activeCalls.clear()
            }
            runCatching { serverSocket.close() }
            runCatching { executor.shutdownNow() }
        }
    }

    /**
     * Streams a remote video into sequential time-sliced chunks via libffmpeg.so + LoopbackMediaProxy,
     * emitting each chunk as soon as it is finalized on disk so chunk 1 playback + chunk-by-chunk subtitle translation start immediately.
     */
    suspend fun downloadVideoInChunks(
        context: Context,
        streamInfo: ResolvedStreamInfo,
        workDir: File,
        chunkDurationSec: Int = 20,
        processId: String = "save_mp4",
        onProgress: (Float, String) -> Unit,
        onChunkReady: suspend (VideoChunkInfo) -> Unit,
    ): List<VideoChunkInfo> = withContext(Dispatchers.IO) {
        workDir.mkdirs()
        workDir.listFiles()?.forEach { it.deleteRecursively() }
        val segmentsCsv = File(workDir, "segments.csv")
        val useTs = streamInfo.canUseMpegTs
        val segFormat = if (useTs) "mpegts" else "matroska"
        val ext = if (useTs) "ts" else "mkv"

        val localProxy = LoopbackMediaProxy(streamInfo.httpHeaders)
        val localVideoUrl = localProxy.proxiedUrl(streamInfo.videoUrl)
        val localAudioUrl = streamInfo.audioUrl?.takeIf { it.isNotBlank() }?.let { localProxy.proxiedUrl(it) }

        fun MutableList<String>.addProxyInput(url: String) {
            add("-reconnect")
            add("1")
            add("-reconnect_streamed")
            add("1")
            add("-reconnect_delay_max")
            add("5")
            add("-i")
            add(url)
        }

        val args = mutableListOf(
            "-nostdin", "-y",
            "-hide_banner", "-loglevel", "warning",
            "-stats_period", "1",
        )
        args.addProxyInput(localVideoUrl)
        if (!localAudioUrl.isNullOrBlank()) {
            args.addProxyInput(localAudioUrl)
            args.addAll(listOf("-map", "0:v:0", "-map", "1:a:0"))
        } else {
            args.addAll(listOf("-map", "0:v:0", "-map", "0:a:0?"))
        }
        args.addAll(
            listOf(
                "-c", "copy",
                "-f", "segment",
                "-segment_time", chunkDurationSec.coerceIn(15, 90).toString(),
                "-segment_format", segFormat,
                "-reset_timestamps", "1",
                "-segment_list_type", "csv",
                "-segment_list", segmentsCsv.absolutePath,
                File(workDir, "chunk_%03d.$ext").absolutePath,
            ),
        )

        AppLogger.i(TAG, "Starting chunked ffmpeg download (${chunkDurationSec}s slices, fmt=$segFormat, proxyPort=${localProxy.port})")
        val proc = startFfmpegProcess(context, args)
        registerNativeProcess(processId, proc)

        val outputTail = ArrayList<String>(20)
        val drainJob = launch {
            runCatching {
                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val s = raw.trim()
                        if (s.isNotEmpty()) {
                            synchronized(outputTail) {
                                outputTail.add(s)
                                if (outputTail.size > 20) outputTail.removeAt(0)
                            }
                        }
                    }
                }
            }
        }

        val emittedFiles = HashSet<String>()
        val chunks = ArrayList<VideoChunkInfo>()
        var downloadSucceeded = false

        try {
            while (proc.isAlive) {
                currentCoroutineContext().ensureActive()
                pollSegmentChunks(
                    segmentsCsv = segmentsCsv,
                    workDir = workDir,
                    emittedFiles = emittedFiles,
                    chunks = chunks,
                    durationSec = streamInfo.durationSec,
                    offsetSec = 0.0,
                    labelPrefix = "Chunk",
                    labelSuffix = "ready",
                    onProgress = onProgress,
                    onReady = onChunkReady,
                )
                delay(200L)
            }
            drainJob.join()
            pollSegmentChunks(
                segmentsCsv = segmentsCsv,
                workDir = workDir,
                emittedFiles = emittedFiles,
                chunks = chunks,
                durationSec = streamInfo.durationSec,
                offsetSec = 0.0,
                labelPrefix = "Chunk",
                labelSuffix = "ready",
                onProgress = onProgress,
                onReady = onChunkReady,
            )
            val rc = proc.exitValue()
            if (rc != 0 || chunks.isEmpty()) {
                val errTail = synchronized(outputTail) { outputTail.joinToString("\n") }
                throw IllegalStateException("Chunked download failed (ffmpeg rc=$rc): $errTail")
            }
            onProgress(100f, "All ${chunks.size} video chunks downloaded")
            AppLogger.i(TAG, "Chunked download complete: ${chunks.size} chunks")
            downloadSucceeded = true
            chunks
        } finally {
            unregisterNativeProcess(processId, proc)
            if (proc.isAlive) {
                proc.destroyForcibly()
            }
            drainJob.cancel()
            localProxy.close()
            if (!downloadSucceeded) {
                runCatching { segmentsCsv.delete() }
                workDir.listFiles()?.filter { it.name.startsWith("chunk_") }?.forEach {
                    runCatching { it.delete() }
                }
            }
        }
    }

    /**
     * Downloads ONLY the audio track into adaptive sequential 16 kHz mono 24 kbps ADTS AAC chunks (~3 KB/sec)
     * so live video streaming in libmpv is never slowed down or interrupted by video chunking.
     */
    suspend fun downloadAudioInChunks(
        context: Context,
        streamInfo: ResolvedStreamInfo,
        workDir: File,
        existingProxy: LoopbackMediaProxy? = null,
        chunkDurationSec: Int = computeAdaptiveAudioChunkSec(streamInfo.durationSec),
        startOffsetSec: Double = 0.0,
        processId: String = "relay_audio",
        onProgress: (Float, String) -> Unit,
        onAudioChunkReady: suspend (VideoChunkInfo) -> Unit,
    ): List<VideoChunkInfo> = withContext(Dispatchers.IO) {
        workDir.mkdirs()
        workDir.listFiles()?.forEach { it.deleteRecursively() }
        val segmentsCsv = File(workDir, "audio_segments.csv")
        val ownedProxy = if (existingProxy == null) LoopbackMediaProxy(streamInfo.httpHeaders) else null
        val proxy = existingProxy ?: ownedProxy!!
        val sourceUrl = streamInfo.audioUrl?.takeIf { it.isNotBlank() } ?: streamInfo.videoUrl
        val localAudioUrl = proxy.proxiedUrl(sourceUrl)
        val segSec = chunkDurationSec.coerceIn(12, 60)
        val safeOffsetSec = if (startOffsetSec >= 1.0) startOffsetSec else 0.0

        val args = buildList {
            add("-nostdin")
            add("-y")
            add("-hide_banner")
            add("-loglevel")
            add("warning")
            add("-err_detect")
            add("ignore_err")
            add("-reconnect")
            add("1")
            add("-reconnect_streamed")
            add("1")
            add("-reconnect_delay_max")
            add("5")
            if (safeOffsetSec > 0.0) {
                add("-ss")
                add(String.format(Locale.US, "%.2f", safeOffsetSec))
            }
            add("-i")
            add(localAudioUrl)
            add("-vn")
            add("-sn")
            add("-dn")
            add("-ac")
            add("1")
            add("-ar")
            add("16000")
            add("-c:a")
            add("aac")
            add("-b:a")
            add("24k")
            add("-f")
            add("segment")
            add("-segment_time")
            add(segSec.toString())
            add("-segment_format")
            add("adts")
            add("-reset_timestamps")
            add("1")
            add("-segment_list_type")
            add("csv")
            add("-segment_list")
            add(segmentsCsv.absolutePath)
            add(File(workDir, "audio_%03d.aac").absolutePath)
        }

        AppLogger.i(TAG, "Starting adaptive audio-only chunk stream (${segSec}s slices, offset=${safeOffsetSec.toInt()}s, dur=${streamInfo.durationSec.toInt()}s, proxyPort=${proxy.port})")
        val proc = startFfmpegProcess(context, args)
        registerNativeProcess(processId, proc)

        val outputTail = ArrayList<String>(20)
        val drainJob = launch {
            runCatching {
                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val s = raw.trim()
                        if (s.isNotEmpty()) {
                            synchronized(outputTail) {
                                outputTail.add(s)
                                if (outputTail.size > 20) outputTail.removeAt(0)
                            }
                        }
                    }
                }
            }
        }

        val emittedFiles = HashSet<String>()
        val chunks = ArrayList<VideoChunkInfo>()
        var streamSucceeded = false

        try {
            while (proc.isAlive) {
                currentCoroutineContext().ensureActive()
                pollSegmentChunks(
                    segmentsCsv = segmentsCsv,
                    workDir = workDir,
                    emittedFiles = emittedFiles,
                    chunks = chunks,
                    durationSec = streamInfo.durationSec,
                    offsetSec = safeOffsetSec,
                    labelPrefix = "Audio chunk",
                    labelSuffix = "queued",
                    onProgress = onProgress,
                    onReady = onAudioChunkReady,
                )
                delay(180L)
            }
            drainJob.join()
            pollSegmentChunks(
                segmentsCsv = segmentsCsv,
                workDir = workDir,
                emittedFiles = emittedFiles,
                chunks = chunks,
                durationSec = streamInfo.durationSec,
                offsetSec = safeOffsetSec,
                labelPrefix = "Audio chunk",
                labelSuffix = "queued",
                onProgress = onProgress,
                onReady = onAudioChunkReady,
            )
            val rc = proc.exitValue()
            if (rc != 0 || chunks.isEmpty()) {
                val errTail = synchronized(outputTail) { outputTail.joinToString("\n") }
                throw IllegalStateException("Audio-only chunk stream failed (ffmpeg rc=$rc): $errTail")
            }
            onProgress(100f, "All ${chunks.size} audio chunks queued for Whisper")
            AppLogger.i(TAG, "Audio-only chunk stream complete: ${chunks.size} chunks (${segSec}s adaptive)")
            streamSucceeded = true
            chunks
        } finally {
            unregisterNativeProcess(processId, proc)
            if (proc.isAlive) {
                proc.destroyForcibly()
            }
            drainJob.cancel()
            ownedProxy?.close()
            if (!streamSucceeded) {
                runCatching { segmentsCsv.delete() }
                workDir.listFiles()?.filter { it.name.startsWith("audio_") && it.name.endsWith(".aac") }?.forEach {
                    runCatching { it.delete() }
                }
            }
        }
    }

    private suspend fun pollSegmentChunks(
        segmentsCsv: File,
        workDir: File,
        emittedFiles: MutableSet<String>,
        chunks: MutableList<VideoChunkInfo>,
        durationSec: Double,
        offsetSec: Double,
        labelPrefix: String,
        labelSuffix: String,
        onProgress: (Float, String) -> Unit,
        onReady: suspend (VideoChunkInfo) -> Unit,
    ) {
        if (!segmentsCsv.exists()) return
        val lines = runCatching { segmentsCsv.readLines() }.getOrDefault(emptyList())
        for (line in lines) {
            val parsed = parseSegmentsCsvLine(line) ?: continue
            val (filename, relStartSec, relEndSec) = parsed
            if (!emittedFiles.add(filename)) continue
            val chunkFile = File(workDir, filename)
            if (!chunkFile.exists() || chunkFile.length() <= 0L) {
                emittedFiles.remove(filename)
                continue
            }
            val absStartSec = relStartSec + offsetSec
            val absEndSec = relEndSec + offsetSec
            val chunkInfo = VideoChunkInfo(
                index = chunks.size,
                path = chunkFile.absolutePath,
                startSec = absStartSec,
                endSec = absEndSec,
            )
            chunks.add(chunkInfo)
            val pct = if (durationSec > 0.0) {
                ((absEndSec / durationSec) * 100.0).toFloat().coerceIn(1f, 99f)
            } else {
                (chunks.size * 10f).coerceIn(5f, 95f)
            }
            val msg = if (offsetSec == 0.0) {
                "$labelPrefix ${chunkInfo.index + 1} $labelSuffix (${absEndSec.toInt()}s)"
            } else {
                "$labelPrefix ${chunkInfo.index + 1} (${absEndSec.toInt()}s) $labelSuffix"
            }
            onProgress(pct, msg)
            onReady(chunkInfo)
        }
    }

    /**
     * Losslessly stitches all downloaded video chunks into a single fast-start MP4 file in the background.
     */
    suspend fun stitchChunksToMp4(
        context: Context,
        chunks: List<VideoChunkInfo>,
        outputMp4: File,
        canUseMpegTs: Boolean,
    ): File = withContext(Dispatchers.IO) {
        require(chunks.isNotEmpty()) { "No chunks available to stitch." }
        outputMp4.parentFile?.mkdirs()
        if (outputMp4.exists()) outputMp4.delete()

        val concatFile = File(outputMp4.parentFile, "${outputMp4.nameWithoutExtension}_concat.txt")
        val listContent = chunks.joinToString("\n") { chunk ->
            val escaped = chunk.path.replace("'", "'\\''")
            "file '$escaped'"
        }
        concatFile.writeText(listContent, Charsets.UTF_8)

        fun runConcat(extraArgs: List<String>): Pair<Int, String> {
            val args = mutableListOf(
                "-nostdin", "-y",
                "-f", "concat",
                "-safe", "0",
                "-i", concatFile.absolutePath,
                "-c", "copy",
            )
            args.addAll(extraArgs)
            args.addAll(listOf("-movflags", "+faststart", outputMp4.absolutePath))
            val proc = startFfmpegProcess(context, args)
            val out = proc.inputStream.bufferedReader().readText()
            val rc = proc.waitFor()
            return rc to out
        }

        try {
            var (rc, out) = if (canUseMpegTs) {
                runConcat(listOf("-bsf:a", "aac_adtstoasc"))
            } else {
                runConcat(emptyList())
            }
            if ((rc != 0 || !outputMp4.exists() || outputMp4.length() == 0L) && canUseMpegTs) {
                AppLogger.w(TAG, "Concat with aac_adtstoasc failed (rc=$rc), retrying plain -c copy...")
                if (outputMp4.exists()) outputMp4.delete()
                val retry = runConcat(emptyList())
                rc = retry.first
                out = retry.second
            }
            if (rc != 0 || !outputMp4.exists() || outputMp4.length() == 0L) {
                throw IllegalStateException("Failed to stitch chunks into MP4 (rc=$rc): ${out.takeLast(600)}")
            }
            AppLogger.i(TAG, "Stitched ${chunks.size} chunks -> ${outputMp4.name} (${outputMp4.length() / (1024 * 1024)} MB)")
            outputMp4
        } finally {
            runCatching { concatFile.delete() }
        }
    }

    private data class DownloadAttempt(
        val forceIpv4: Boolean,
        val client: String,
        val fmt: String,
        val desktopUa: Boolean,
    )

    suspend fun downloadAudioForRelay(
        url: String,
        destDir: File,
        cookiesFile: File?,
        processId: String = "relay_audio",
        clipSection: MediaClipSection? = null,
    ): File = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        destDir.mkdirs()
        destDir.listFiles()?.filter { it.name.startsWith("subcolab_relay_") }?.forEach { it.delete() }

        if (clipSection != null && clipSection.hasBounds && !clipSection.isValid) {
            throw IllegalArgumentException("Invalid clip section range: ${clipSection.displaySummary()}")
        }
        val sectionArg = clipSection?.toYtDlpSectionArg()
        val ctx = appContext
        if (sectionArg != null && ctx != null) {
            val clipped = runCatching {
                downloadAudioClipViaProxy(
                    context = ctx,
                    url = url,
                    destDir = destDir,
                    baseFileName = "subcolab_relay_audio",
                    cookiesFile = cookiesFile,
                    formatSelector = "bestaudio[ext=m4a]/bestaudio[ext=webm]/bestaudio/18/best",
                    processId = processId,
                    clipSection = clipSection!!,
                    onTransferProgress = null,
                    onProgress = { _, _ -> },
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                AppLogger.w(TAG, "Proxy relay clip failed (${err.message}); falling back to yt-dlp section download.")
            }.getOrNull()
            if (clipped != null) return@withContext clipped
            currentCoroutineContext().ensureActive()
        }

        val isYt = isYouTubeUrl(url)
        val clients = if (isYt) FAST_CLIENTS else listOf("default")
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        var lastError: Throwable? = null

        val selectors = listOf(
            "bestaudio[ext=m4a]/bestaudio[ext=webm]/bestaudio",
            "18/best[vcodec!=none][acodec!=none]/best",
        )

        val attempts = buildList {
            for (selector in selectors) {
                for (client in clients) {
                    add(DownloadAttempt(forceIpv4 = true, client = client, fmt = selector, desktopUa = false))
                }
            }
            if (!isYt) {
                add(DownloadAttempt(forceIpv4 = false, client = "default", fmt = selectors.last(), desktopUa = true))
            }
        }

        for (attempt in attempts) {
            currentCoroutineContext().ensureActive()
            val result = runCatching {
                val outTemplate = File(destDir, "subcolab_relay_audio.%(ext)s").absolutePath
                val plan = SmartDownloadExecutor.buildInitialPlan(
                    url = url,
                    turboMultiStreamEnabled = false,
                    nonYoutubeStreamCount = SmartDownloadExecutor.YOUTUBE_MAX_FRAGMENTS,
                    forceIpv4 = attempt.forceIpv4,
                    desktopUa = attempt.desktopUa,
                )
                val req = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--newline")
                    addOption("--socket-timeout", "15")
                    SmartDownloadExecutor.applyPlanToYtDlpRequest(this, plan)
                    if (!isYt) addOption("--geo-bypass")
                    if (attempt.desktopUa) addOption("--user-agent", DESKTOP_USER_AGENT)
                    if (sectionArg != null) addOption("--download-sections", sectionArg)
                    addOption("-f", attempt.fmt)
                    addOption("-o", outTemplate)
                    if (attempt.client != "default") {
                        addOption("--extractor-args", "youtube:player_client=${attempt.client}")
                    }
                    if (cookiesArg != null) addOption("--cookies", cookiesArg)
                }
                executeYtDlpCancellable(req, processId)
                destDir.listFiles()?.firstOrNull {
                    it.name.startsWith("subcolab_relay_audio.") &&
                        !TempCacheSweeper.isYtDlpOrTempPartialName(it.name) &&
                        it.length() > 0
                } ?: throw IllegalStateException("Relayed audio file not found after yt-dlp finished.")
            }.onFailure { err ->
                TempCacheSweeper.cleanupDownloadWorkDirPartials(destDir, listOf("subcolab_relay_"))
                if (err is CancellationException) throw err
                AppLogger.w(TAG, "Audio relay (${attempt.client}, sel=${attempt.fmt.take(18)}) failed: ${err.message}")
            }
            if (result.isSuccess) return@withContext result.getOrThrow()
            currentCoroutineContext().ensureActive()
            lastError = result.exceptionOrNull()
        }
        TempCacheSweeper.cleanupDownloadWorkDirPartials(destDir, listOf("subcolab_relay_"))
        throw lastError ?: IllegalStateException("Phone audio relay download failed.")
    }

    private suspend fun downloadMp4ClipViaProxy(
        context: Context,
        url: String,
        outputMp4: File,
        cookiesFile: File?,
        maxHeight: Int,
        processId: String,
        clipSection: MediaClipSection,
        onTransferProgress: ((YtDlpTransferProgress) -> Unit)?,
        onProgress: (Float, String) -> Unit,
    ): File {
        val clientsToTry: List<List<String>?> = if (isYouTubeUrl(url)) {
            listOf(listOf("mweb"), listOf("default"), listOf("android_vr"))
        } else {
            listOf(null)
        }
        var lastError: Throwable? = null
        for (clientFilter in clientsToTry) {
            currentCoroutineContext().ensureActive()
            val resolved = runCatching {
                resolveStreamInfo(
                    url = url,
                    cookiesFile = cookiesFile,
                    maxHeight = maxHeight,
                    processId = processId,
                    clientsOverride = clientFilter,
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }.getOrNull() ?: continue
            currentCoroutineContext().ensureActive()

            val startSec = (clipSection.startSec ?: 0).coerceAtLeast(0)
            val endSec = clipSection.endSec
            if (resolved.durationSec >= 1.0 && startSec >= resolved.durationSec.toInt()) {
                throw IllegalArgumentException(
                    "Section start (${MediaClipSection.formatHms(startSec)}) is past video duration (${MediaClipSection.formatHms(resolved.durationSec.toInt())}).",
                )
            }

            val effectiveEndSec = when {
                endSec != null && resolved.durationSec > 0.0 -> minOf(endSec.toDouble(), resolved.durationSec)
                endSec != null -> endSec.toDouble()
                resolved.durationSec > 0.0 -> resolved.durationSec
                else -> 0.0
            }
            val targetDurationSec = (effectiveEndSec - startSec.toDouble()).takeIf { it > 0.0 } ?: 0.0
            val clipLenSec = endSec?.let { (it - startSec).coerceAtLeast(1) }

            AppLogger.i(
                TAG,
                "Starting loopback-proxied MP4 section download (${clipSection.displaySummary()}, client=${resolved.clientUsed}, split=${resolved.audioUrl != null}, targetDur=${targetDurationSec.toInt()}s)",
            )
            onProgress(0f, "Starting section download...")
            onTransferProgress?.invoke(YtDlpTransferProgress(percent = 0))

            val attemptOutcome = runCatching {
                LoopbackMediaProxy(resolved.httpHeaders).use { localProxy ->
                    val localVideoUrl = localProxy.proxiedUrl(resolved.videoUrl)
                    val localAudioUrl = resolved.audioUrl?.takeIf { it.isNotBlank() }?.let { localProxy.proxiedUrl(it) }

                    fun buildClipArgs(forceAacAudio: Boolean): List<String> = buildList {
                        add("-nostdin")
                        add("-y")
                        add("-hide_banner")
                        add("-loglevel")
                        add("warning")
                        add("-stats_period")
                        add("0.5")
                        add("-progress")
                        add("pipe:1")

                        fun addInput(proxiedUrl: String) {
                            add("-reconnect")
                            add("1")
                            add("-reconnect_streamed")
                            add("1")
                            add("-reconnect_delay_max")
                            add("5")
                            if (startSec > 0) {
                                add("-ss")
                                add(startSec.toString())
                            }
                            add("-i")
                            add(proxiedUrl)
                        }

                        addInput(localVideoUrl)
                        if (!localAudioUrl.isNullOrBlank()) {
                            addInput(localAudioUrl)
                            addAll(listOf("-map", "0:v:0", "-map", "1:a:0"))
                        } else {
                            addAll(listOf("-map", "0:v:0", "-map", "0:a:0?"))
                        }

                        if (clipLenSec != null) {
                            add("-t")
                            add(clipLenSec.toString())
                        }
                        addAll(listOf("-c:v", "copy"))
                        if (forceAacAudio) {
                            addAll(listOf("-c:a", "aac", "-b:a", "192k"))
                        } else {
                            addAll(listOf("-c:a", "copy"))
                        }
                        addAll(listOf("-avoid_negative_ts", "make_zero", "-movflags", "+faststart", outputMp4.absolutePath))
                    }

                    if (outputMp4.exists()) outputMp4.delete()
                    var (rc, errTail) = runTrackedFfmpegClip(
                        context = context,
                        processId = processId,
                        args = buildClipArgs(forceAacAudio = false),
                        targetDurationSec = targetDurationSec,
                        onTransferProgress = onTransferProgress,
                        onProgress = onProgress,
                    )
                    if (rc != 0 || !outputMp4.exists() || outputMp4.length() == 0L) {
                        currentCoroutineContext().ensureActive()
                        AppLogger.w(TAG, "Proxy MP4 section stream-copy failed (client=${resolved.clientUsed}, rc=$rc): ${errTail.takeLast(220)}; retrying AAC...")
                        if (outputMp4.exists()) outputMp4.delete()
                        val retryRes = runTrackedFfmpegClip(
                            context = context,
                            processId = processId,
                            args = buildClipArgs(forceAacAudio = true),
                            targetDurationSec = targetDurationSec,
                            onTransferProgress = onTransferProgress,
                            onProgress = onProgress,
                        )
                        rc = retryRes.first
                        errTail = retryRes.second
                    }
                    if (rc != 0 || !outputMp4.exists() || outputMp4.length() == 0L) {
                        throw IllegalStateException("Section MP4 download failed (ffmpeg rc=$rc): ${errTail.takeLast(320)}")
                    }
                    outputMp4
                }
            }.onFailure { err ->
                runCatching { outputMp4.delete() }
                if (err is CancellationException) throw err
                AppLogger.w(TAG, "Proxied MP4 section attempt (client=${resolved.clientUsed}) failed: ${err.message}")
            }
            if (attemptOutcome.isSuccess) {
                val outFile = attemptOutcome.getOrThrow()
                AppLogger.i(TAG, "Proxied MP4 section download complete (${outFile.length() / (1024 * 1024)} MB, client=${resolved.clientUsed}, section=${clipSection.displaySummary()})")
                return outFile
            }
            lastError = attemptOutcome.exceptionOrNull()
        }
        throw lastError ?: IllegalStateException("Could not download MP4 section via loopback proxy.")
    }

    private suspend fun downloadAudioClipViaProxy(
        context: Context,
        url: String,
        destDir: File,
        baseFileName: String,
        cookiesFile: File?,
        formatSelector: String,
        processId: String,
        clipSection: MediaClipSection,
        onTransferProgress: ((YtDlpTransferProgress) -> Unit)?,
        onProgress: (Float, String) -> Unit,
    ): File {
        val clientsToTry: List<List<String>?> = if (isYouTubeUrl(url)) {
            listOf(listOf("mweb"), listOf("default"), listOf("android_vr"))
        } else {
            listOf(null)
        }
        var lastError: Throwable? = null
        for (clientFilter in clientsToTry) {
            currentCoroutineContext().ensureActive()
            val resolved = runCatching {
                resolveAudioClipStream(
                    url = url,
                    cookiesFile = cookiesFile,
                    formatSelector = formatSelector,
                    processId = processId,
                    clientsOverride = clientFilter,
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }.getOrNull() ?: continue
            currentCoroutineContext().ensureActive()

            val startSec = (clipSection.startSec ?: 0).coerceAtLeast(0)
            val endSec = clipSection.endSec
            if (resolved.durationSec >= 1.0 && startSec >= resolved.durationSec.toInt()) {
                throw IllegalArgumentException(
                    "Section start (${MediaClipSection.formatHms(startSec)}) is past track duration (${MediaClipSection.formatHms(resolved.durationSec.toInt())}).",
                )
            }

            val effectiveEndSec = when {
                endSec != null && resolved.durationSec > 0.0 -> minOf(endSec.toDouble(), resolved.durationSec)
                endSec != null -> endSec.toDouble()
                resolved.durationSec > 0.0 -> resolved.durationSec
                else -> 0.0
            }
            val targetDurationSec = (effectiveEndSec - startSec.toDouble()).takeIf { it > 0.0 } ?: 0.0
            val clipLenSec = endSec?.let { (it - startSec).coerceAtLeast(1) }

            val copyExt = when (resolved.ext.lowercase()) {
                "webm", "opus", "ogg", "oga", "flac", "m4a", "mp3", "wav" -> resolved.ext.lowercase()
                "mp4", "aac" -> "m4a"
                else -> "m4a"
            }
            val copyTarget = File(destDir, "$baseFileName.$copyExt")
            val aacFallbackTarget = File(destDir, "$baseFileName.m4a")

            AppLogger.i(TAG, "Starting loopback-proxied audio section download (${clipSection.displaySummary()}, ext=$copyExt, targetDur=${targetDurationSec.toInt()}s)")
            onProgress(0f, "Starting audio section download...")
            onTransferProgress?.invoke(YtDlpTransferProgress(percent = 0))

            val attemptOutcome = runCatching {
                LoopbackMediaProxy(resolved.httpHeaders).use { localProxy ->
                    val proxiedUrl = localProxy.proxiedUrl(resolved.url)

                    fun buildAudioArgs(targetFile: File, transcodeAac: Boolean): List<String> = buildList {
                        add("-nostdin")
                        add("-y")
                        add("-hide_banner")
                        add("-loglevel")
                        add("warning")
                        add("-stats_period")
                        add("0.5")
                        add("-progress")
                        add("pipe:1")
                        add("-reconnect")
                        add("1")
                        add("-reconnect_streamed")
                        add("1")
                        add("-reconnect_delay_max")
                        add("5")
                        if (startSec > 0) {
                            add("-ss")
                            add(startSec.toString())
                        }
                        add("-i")
                        add(proxiedUrl)
                        if (clipLenSec != null) {
                            add("-t")
                            add(clipLenSec.toString())
                        }
                        addAll(listOf("-vn", "-sn", "-dn"))
                        if (transcodeAac) {
                            addAll(listOf("-c:a", "aac", "-b:a", "256k"))
                        } else {
                            addAll(listOf("-c:a", "copy"))
                        }
                        add(targetFile.absolutePath)
                    }

                    if (copyTarget.exists()) copyTarget.delete()
                    val (rc, errTail) = runTrackedFfmpegClip(
                        context = context,
                        processId = processId,
                        args = buildAudioArgs(copyTarget, transcodeAac = false),
                        targetDurationSec = targetDurationSec,
                        onTransferProgress = onTransferProgress,
                        onProgress = onProgress,
                    )
                    if (rc == 0 && copyTarget.exists() && copyTarget.length() > 0L) {
                        return@use copyTarget
                    }

                    currentCoroutineContext().ensureActive()
                    AppLogger.w(TAG, "Proxy audio section stream-copy failed (rc=$rc): ${errTail.takeLast(220)}; retrying AAC encode...")
                    if (copyTarget.exists()) copyTarget.delete()
                    if (aacFallbackTarget.exists()) aacFallbackTarget.delete()
                    val (rc2, errTail2) = runTrackedFfmpegClip(
                        context = context,
                        processId = processId,
                        args = buildAudioArgs(aacFallbackTarget, transcodeAac = true),
                        targetDurationSec = targetDurationSec,
                        onTransferProgress = onTransferProgress,
                        onProgress = onProgress,
                    )
                    if (rc2 != 0 || !aacFallbackTarget.exists() || aacFallbackTarget.length() == 0L) {
                        throw IllegalStateException("Section audio download failed (ffmpeg rc=$rc2): ${errTail2.takeLast(320)}")
                    }
                    aacFallbackTarget
                }
            }.onFailure { err ->
                runCatching { copyTarget.delete() }
                runCatching { aacFallbackTarget.delete() }
                if (err is CancellationException) throw err
                AppLogger.w(TAG, "Proxied audio section attempt failed: ${err.message}")
            }
            if (attemptOutcome.isSuccess) {
                val outFile = attemptOutcome.getOrThrow()
                AppLogger.i(TAG, "Proxied audio section complete: ${outFile.name} (${outFile.length() / 1024} KB)")
                return outFile
            }
            lastError = attemptOutcome.exceptionOrNull()
        }
        throw lastError ?: IllegalStateException("Could not download audio section via loopback proxy.")
    }

    suspend fun downloadMp4ForSave(
        url: String,
        outputMp4: File,
        cookiesFile: File?,
        maxHeight: Int = 720,
        processId: String = "save_mp4",
        clipSection: MediaClipSection? = null,
        turboMultiStreamEnabled: Boolean = false,
        nonYoutubeStreamCount: Int = SmartDownloadExecutor.MAX_NON_YT_STREAMS,
        autoResumeEnabled: Boolean = true,
        onRecoveryStatus: ((String) -> Unit)? = null,
        onTransferProgress: ((YtDlpTransferProgress) -> Unit)? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        outputMp4.parentFile?.mkdirs()

        if (clipSection != null && clipSection.hasBounds && !clipSection.isValid) {
            throw IllegalArgumentException("Invalid clip section range: ${clipSection.displaySummary()}")
        }
        val sectionArg = clipSection?.toYtDlpSectionArg()
        val hLabel = if (maxHeight <= 0) "Best" else "${maxHeight.coerceIn(360, 4320)}p"
        val normalizedMaxHeight = if (maxHeight <= 0) 0 else maxHeight.coerceIn(360, 4320)
        val ctx = appContext
        if (sectionArg != null && ctx != null) {
            val proxyResult = try {
                downloadMp4ClipViaProxy(
                    context = ctx,
                    url = url,
                    outputMp4 = outputMp4,
                    cookiesFile = cookiesFile,
                    maxHeight = normalizedMaxHeight,
                    processId = processId,
                    clipSection = clipSection!!,
                    onTransferProgress = onTransferProgress,
                    onProgress = onProgress,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (argErr: IllegalArgumentException) {
                throw argErr
            } catch (err: Throwable) {
                AppLogger.w(TAG, "Proxied MP4 section download failed (${err.message}); falling back to yt-dlp section download.")
                null
            }
            if (proxyResult != null) return@withContext proxyResult
            currentCoroutineContext().ensureActive()
        }

        val isYt = isYouTubeUrl(url)
        val clients = if (isYt) FAST_CLIENTS else listOf("default")
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        val formatFallbacks = videoFormatFallbacks(normalizedMaxHeight)

        var currentPlan = SmartDownloadExecutor.buildInitialPlan(
            url = url,
            turboMultiStreamEnabled = turboMultiStreamEnabled,
            nonYoutubeStreamCount = nonYoutubeStreamCount,
            forceIpv4 = true,
            desktopUa = false,
        )
        var clientIdx = 0
        var fmtIdx = 0
        var lastError: Throwable? = null
        var lastPercent = -1

        while (true) {
            currentCoroutineContext().ensureActive()
            val client = clients[clientIdx.coerceIn(0, clients.lastIndex)]
            val fmt = formatFallbacks[fmtIdx.coerceIn(0, formatFallbacks.lastIndex)]

            if (currentPlan.waitForConnectivityBeforeRun) {
                SmartDownloadExecutor.waitForConnectivityAndBackoff(
                    context = appContext,
                    attemptNumber = currentPlan.attemptNumber,
                    onStatus = onRecoveryStatus,
                )
            }
            SmartDownloadExecutor.prepareTargetFilesForPlan(outputMp4, currentPlan)

            val recentLines = ArrayList<String>(16)
            AppLogger.i(
                TAG,
                "Starting MP4 download attempt=${currentPlan.attemptNumber}/${SmartDownloadExecutor.MAX_ATTEMPTS} " +
                    "mode=${currentPlan.downloaderMode} N=${currentPlan.streamCount} continue=${currentPlan.useContinue} " +
                    "client=$client target=$hLabel ipv4=${currentPlan.forceIpv4} ua=${currentPlan.desktopUa} section=${sectionArg ?: "full"}",
            )

            val result = runCatching {
                val req = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--newline")
                    addOption("--progress-delta", "2")
                    addOption("--socket-timeout", "15")
                    SmartDownloadExecutor.applyPlanToYtDlpRequest(this, currentPlan)
                    if (!isYt) addOption("--geo-bypass")
                    if (currentPlan.desktopUa) addOption("--user-agent", DESKTOP_USER_AGENT)
                    if (sectionArg != null) addOption("--download-sections", sectionArg)
                    addOption("-f", fmt)
                    addOption("--merge-output-format", "mp4")
                    addOption("--add-metadata")
                    addOption("-o", outputMp4.absolutePath)
                    if (client != "default") {
                        addOption("--extractor-args", "youtube:player_client=$client")
                    }
                    if (cookiesArg != null) addOption("--cookies", cookiesArg)
                }
                executeYtDlpCancellable(req, processId) { progress, etaInSeconds, line ->
                    if (line.isNotBlank()) {
                        synchronized(recentLines) {
                            recentLines.add(line)
                            if (recentLines.size > 16) recentLines.removeAt(0)
                        }
                    }
                    val tp = parseYtDlpTransferProgress(progress, etaInSeconds, line)
                    if (tp.percent in 0..100) {
                        lastPercent = maxOf(lastPercent, tp.percent)
                    }
                    onProgress(progress, line)
                    onTransferProgress?.invoke(tp)
                }
                if (!outputMp4.exists() || outputMp4.length() == 0L) {
                    throw IllegalStateException("Merged MP4 output file was empty.")
                }
                outputMp4
            }

            if (result.isSuccess) {
                TempCacheSweeper.cleanupPartialDownloadSiblings(outputMp4, deleteTargetToo = false)
                val file = result.getOrThrow()
                AppLogger.i(
                    TAG,
                    "MP4 download complete (${file.length() / (1024 * 1024)} MB, attempt=${currentPlan.attemptNumber}, mode=${currentPlan.downloaderMode}, client=$client)",
                )
                return@withContext file
            }

            val err = result.exceptionOrNull()!!
            if (err is CancellationException) throw err
            currentCoroutineContext().ensureActive()
            lastError = err

            val errSummary = buildString {
                append(err.message.orEmpty())
                val tail = synchronized(recentLines) { recentLines.joinToString("\n") }
                if (tail.isNotBlank()) {
                    append('\n')
                    append(tail)
                }
            }
            AppLogger.w(TAG, "MP4 attempt ${currentPlan.attemptNumber} ($client, ${currentPlan.downloaderMode}) failed: ${err.message}")

            val partBytes = TempCacheSweeper.findResumablePartBytes(outputMp4)
            val hadBytes = partBytes > 0L || lastPercent > 0 || (outputMp4.exists() && outputMp4.length() > 0L)
            val diagnosis = SmartDownloadExecutor.classifyDownloadError(
                errorText = errSummary,
                hadDownloadedBytes = hadBytes,
                usedAria2OrParallel = currentPlan.downloaderMode == SmartDownloaderMode.ARIA2C_MULTI ||
                    currentPlan.streamCount > 2,
            )

            if (diagnosis == DownloadErrorDiagnosis.FATAL_NO_RETRY) {
                TempCacheSweeper.cleanupPartialDownloadSiblings(outputMp4, deleteTargetToo = true)
                val friendly = SmartDownloadExecutor.buildPlaylistAccessErrorMessage(errSummary, url)
                throw if (friendly != null) IllegalStateException(friendly, err) else err
            }

            if (!autoResumeEnabled) {
                // Keep .part when manually resumable via Canceled / Error tab
                if (partBytes > 0L) {
                    throw ResumableDownloadException(
                        partialOutputPath = outputMp4.absolutePath,
                        lastProgressPercent = lastPercent,
                        message = err.message ?: "Download interrupted",
                        cause = err,
                    )
                }
                TempCacheSweeper.cleanupPartialDownloadSiblings(outputMp4, deleteTargetToo = true)
                throw err
            }

            val nextPlan = SmartDownloadExecutor.planNextRecoveryStep(currentPlan, diagnosis)
            if (nextPlan == null) {
                if (partBytes > 0L) {
                    throw ResumableDownloadException(
                        partialOutputPath = outputMp4.absolutePath,
                        lastProgressPercent = lastPercent,
                        message = err.message ?: "Download failed after ${SmartDownloadExecutor.MAX_ATTEMPTS} attempts",
                        cause = err,
                    )
                }
                TempCacheSweeper.cleanupPartialDownloadSiblings(outputMp4, deleteTargetToo = true)
                throw lastError ?: IllegalStateException("Failed to download $hLabel MP4.")
            }

            if (isYt && (diagnosis == DownloadErrorDiagnosis.EXPIRED_SIGNED_URL || partBytes == 0L)) {
                clientIdx = (clientIdx + 1) % clients.size
                if (clientIdx == 0 && fmtIdx < formatFallbacks.lastIndex) {
                    fmtIdx++
                }
            } else if (!isYt && errSummary.contains("requested format is not available", ignoreCase = true) && fmtIdx < formatFallbacks.lastIndex) {
                fmtIdx++
            }
            nextPlan.diagnosisReason?.let { reason ->
                AppLogger.i(TAG, "[Auto-Resume] $reason (next attempt=${nextPlan.attemptNumber}/${SmartDownloadExecutor.MAX_ATTEMPTS})")
                onRecoveryStatus?.invoke(reason)
            }
            currentPlan = nextPlan
        }
        TempCacheSweeper.cleanupPartialDownloadSiblings(outputMp4, deleteTargetToo = true)
        throw lastError ?: IllegalStateException("Failed to download $hLabel MP4.")
    }

    /**
     * Inspects available video heights & audio formats (-F equivalent via -J), plus music tags
     * strictly on the phone network without starting any download or Colab runtime.
     */
    suspend fun inspectMediaFormats(
        url: String,
        cookiesFile: File?,
        processId: String = "inspect_formats",
    ): InspectedMediaFormats? = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        val isYt = isYouTubeUrl(url)
        val attempts = if (isYt) {
            FAST_CLIENTS.map { ResolveAttempt(client = it, forceIpv4 = true, desktopUa = false, fmt = "") }
        } else {
            listOf(
                ResolveAttempt(client = "default", forceIpv4 = true, desktopUa = false, fmt = ""),
                ResolveAttempt(client = "default", forceIpv4 = false, desktopUa = true, fmt = ""),
            )
        }

        var fallback: InspectedMediaFormats? = null
        for (attempt in attempts) {
            currentCoroutineContext().ensureActive()
            val inspected = runCatching {
                val req = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("-J")
                    addOption("--socket-timeout", "10")
                    if (attempt.forceIpv4) addOption("--force-ipv4")
                    if (!isYt) addOption("--geo-bypass")
                    if (attempt.desktopUa) addOption("--user-agent", DESKTOP_USER_AGENT)
                    if (attempt.client != "default") {
                        addOption("--extractor-args", "youtube:player_client=${attempt.client}")
                    }
                    if (cookiesArg != null) addOption("--cookies", cookiesArg)
                }
                val rawOut = executeYtDlpCancellable(req, processId).out
                val jsonLine = rawOut.lineSequence()
                    .map { it.trim() }
                    .lastOrNull { it.startsWith("{") && it.endsWith("}") }
                    ?: return@runCatching null
                parseInspectedFormatsJson(jsonLine)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                AppLogger.w(TAG, "inspectMediaFormats(${attempt.client}) failed: ${err.message}")
            }.getOrNull()

            currentCoroutineContext().ensureActive()
            if (inspected != null) {
                if (fallback == null) fallback = inspected
                if (inspected.audioFormats.isNotEmpty()) {
                    AppLogger.i(
                        TAG,
                        "Inspected formats (${attempt.client}): audio=${inspected.audioFormats.size}, heights=${inspected.videoHeights}",
                    )
                    return@withContext inspected
                }
            }
        }
        fallback
    }

    /**
     * Expands an explicit playlist/album link into individual track/video URLs strictly on the phone network
     * via `yt-dlp --flat-playlist -J`, capped at [maxItems] items so mobile bandwidth/storage stay predictable.
     */
    suspend fun extractPlaylistWithTitle(
        url: String,
        cookiesFile: File?,
        maxItems: Int = 50,
        processId: String = "inspect_playlist",
    ): PlaylistInspectionResult = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        val isYt = isYouTubeUrl(url)
        val cap = maxItems.coerceIn(1, 50)
        val isAccountOnly = com.subcolab.android.util.UrlUnwrapper.isAccountOnlyPlaylistUrl(url)
        val reqResult = runCatching {
            currentCoroutineContext().ensureActive()
            val req = YoutubeDLRequest(url).apply {
                addOption("--yes-playlist")
                addOption("--flat-playlist")
                addOption("--dump-single-json")
                addOption("--playlist-end", cap.toString())
                addOption("--ignore-errors")
                addOption("--no-warnings")
                addOption("--socket-timeout", "12")
                addOption("--force-ipv4")
                if (!isYt) {
                    addOption("--geo-bypass")
                    addOption("--user-agent", DESKTOP_USER_AGENT)
                }
                if (cookiesArg != null) addOption("--cookies", cookiesArg)
            }
            val rawOut = executeYtDlpCancellable(req, processId).out
            currentCoroutineContext().ensureActive()
            val parsed = parseFlatPlaylistWithTitle(rawOut, sourcePlaylistUrl = url, maxItems = cap)
            if (parsed.entries.isEmpty() && isAccountOnly && cookiesArg == null) {
                parsed.copy(errorMessage = SmartDownloadExecutor.ACTIONABLE_PLAYLIST_ERROR)
            } else {
                parsed
            }
        }
        reqResult.getOrElse { err ->
            if (err is CancellationException) throw err
            val msg = err.message.orEmpty()
            AppLogger.w(TAG, "extractPlaylistWithTitle failed: $msg")
            val friendly = SmartDownloadExecutor.buildPlaylistAccessErrorMessage(msg, url)
                ?: if (isAccountOnly) SmartDownloadExecutor.ACTIONABLE_PLAYLIST_ERROR else null
            PlaylistInspectionResult(errorMessage = friendly ?: msg.takeIf { it.isNotBlank() })
        }
    }

    suspend fun resolveBilingualTitle(rawTitle: String): String = withContext(Dispatchers.IO) {
        val clean = rawTitle.replace(Regex("\\s+"), " ").trim()
        if (clean.isBlank() || !hasNonEnglishScript(clean)) return@withContext clean
        runCatching {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=en&dt=t&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            val quickClient = OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .callTimeout(6, TimeUnit.SECONDS)
                .build()
            quickClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use clean
                val translated = parseGoogleTranslateGtxTitle(resp.body?.string().orEmpty())
                combineEnglishAndOriginalTitle(clean, translated)
            }
        }.getOrDefault(clean)
    }

    suspend fun extractPlaylistEntries(
        url: String,
        cookiesFile: File?,
        maxItems: Int = 50,
        processId: String = "inspect_playlist",
    ): List<PlaylistEntry> = extractPlaylistWithTitle(url, cookiesFile, maxItems, processId).entries

    /**
     * Downloads an audio-only track directly on phone mobile/Wi-Fi using [qualityPreference]
     * (single prioritized -f selector without per-file -F listing overhead).
     */
    suspend fun downloadAudioTrack(
        url: String,
        outputDir: File,
        cookiesFile: File?,
        qualityPreference: AudioQualityPreference = AudioQualityPreference.BEST_OPUS,
        preferredFormatId: String? = null,
        processId: String = "save_audio",
        clipSection: MediaClipSection? = null,
        turboMultiStreamEnabled: Boolean = false,
        nonYoutubeStreamCount: Int = SmartDownloadExecutor.MAX_NON_YT_STREAMS,
        autoResumeEnabled: Boolean = true,
        preserveExistingPart: Boolean = false,
        onRecoveryStatus: ((String) -> Unit)? = null,
        onTransferProgress: ((YtDlpTransferProgress) -> Unit)? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        waitForAnyPendingUpdate()
        outputDir.mkdirs()
        if (!preserveExistingPart) {
            outputDir.listFiles()?.filter { it.name.startsWith("raw_audio_") }?.forEach { it.delete() }
        }

        if (clipSection != null && clipSection.hasBounds && !clipSection.isValid) {
            throw IllegalArgumentException("Invalid clip section range: ${clipSection.displaySummary()}")
        }
        val autoSelector = selectorForAudioPreference(qualityPreference)
        val primaryFmt = if (!preferredFormatId.isNullOrBlank()) {
            "${preferredFormatId.trim()}/$autoSelector"
        } else {
            autoSelector
        }
        val sectionArg = clipSection?.toYtDlpSectionArg()
        val ctx = appContext
        if (sectionArg != null && ctx != null) {
            val proxyFile = try {
                downloadAudioClipViaProxy(
                    context = ctx,
                    url = url,
                    destDir = outputDir,
                    baseFileName = "raw_audio_track",
                    cookiesFile = cookiesFile,
                    formatSelector = primaryFmt,
                    processId = processId,
                    clipSection = clipSection!!,
                    onTransferProgress = onTransferProgress,
                    onProgress = onProgress,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (argErr: IllegalArgumentException) {
                throw argErr
            } catch (err: Throwable) {
                AppLogger.w(TAG, "Proxied audio section failed (${err.message}); falling back to yt-dlp section download.")
                null
            }
            if (proxyFile != null) return@withContext proxyFile
            currentCoroutineContext().ensureActive()
        }

        val isYt = isYouTubeUrl(url)
        val clients = if (isYt) FAST_CLIENTS else listOf("default")
        val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        val selectors = if (!preferredFormatId.isNullOrBlank()) {
            listOf(preferredFormatId.trim(), autoSelector)
        } else {
            listOf(autoSelector, "bestaudio/best")
        }

        val probeFile = File(outputDir, "raw_audio_track.audio")
        var currentPlan = SmartDownloadExecutor.buildInitialPlan(
            url = url,
            turboMultiStreamEnabled = turboMultiStreamEnabled,
            nonYoutubeStreamCount = nonYoutubeStreamCount,
            forceIpv4 = true,
            desktopUa = false,
        )
        var clientIdx = 0
        var selIdx = 0
        var lastError: Throwable? = null
        var lastPercent = -1

        while (true) {
            currentCoroutineContext().ensureActive()
            val client = clients[clientIdx.coerceIn(0, clients.lastIndex)]
            val fmt = selectors[selIdx.coerceIn(0, selectors.lastIndex)]

            if (currentPlan.waitForConnectivityBeforeRun) {
                SmartDownloadExecutor.waitForConnectivityAndBackoff(
                    context = appContext,
                    attemptNumber = currentPlan.attemptNumber,
                    onStatus = onRecoveryStatus,
                )
            }
            SmartDownloadExecutor.prepareTargetFilesForPlan(probeFile, currentPlan)

            val recentLines = ArrayList<String>(16)
            AppLogger.i(
                TAG,
                "Downloading audio track attempt=${currentPlan.attemptNumber}/${SmartDownloadExecutor.MAX_ATTEMPTS} " +
                    "mode=${currentPlan.downloaderMode} N=${currentPlan.streamCount} client=$client pref=${qualityPreference.name}",
            )

            val result = runCatching {
                val outTemplate = File(outputDir, "raw_audio_track.%(ext)s").absolutePath
                val req = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--newline")
                    addOption("--progress-delta", "2")
                    addOption("--socket-timeout", "15")
                    SmartDownloadExecutor.applyPlanToYtDlpRequest(this, currentPlan)
                    if (!isYt) addOption("--geo-bypass")
                    if (currentPlan.desktopUa) addOption("--user-agent", DESKTOP_USER_AGENT)
                    if (sectionArg != null) addOption("--download-sections", sectionArg)
                    addOption("-f", fmt)
                    addOption("--add-metadata")
                    addOption("-o", outTemplate)
                    if (client != "default") {
                        addOption("--extractor-args", "youtube:player_client=$client")
                    }
                    if (cookiesArg != null) addOption("--cookies", cookiesArg)
                }
                executeYtDlpCancellable(req, processId) { progress, etaInSeconds, line ->
                    if (line.isNotBlank()) {
                        synchronized(recentLines) {
                            recentLines.add(line)
                            if (recentLines.size > 16) recentLines.removeAt(0)
                        }
                    }
                    val tp = parseYtDlpTransferProgress(progress, etaInSeconds, line)
                    if (tp.percent in 0..100) {
                        lastPercent = maxOf(lastPercent, tp.percent)
                    }
                    onProgress(progress, line)
                    onTransferProgress?.invoke(tp)
                }
                outputDir.listFiles()?.firstOrNull {
                    it.name.startsWith("raw_audio_track.") &&
                        !TempCacheSweeper.isYtDlpOrTempPartialName(it.name) &&
                        it.length() > 0L
                } ?: throw IllegalStateException("Audio download output missing.")
            }

            if (result.isSuccess) {
                val file = result.getOrThrow()
                AppLogger.i(TAG, "Raw audio track downloaded: ${file.name} (${file.length() / 1024} KB)")
                return@withContext file
            }

            val err = result.exceptionOrNull()!!
            if (err is CancellationException) throw err
            currentCoroutineContext().ensureActive()
            lastError = err

            val errSummary = buildString {
                append(err.message.orEmpty())
                val tail = synchronized(recentLines) { recentLines.joinToString("\n") }
                if (tail.isNotBlank()) {
                    append('\n')
                    append(tail)
                }
            }
            AppLogger.w(TAG, "Audio attempt ${currentPlan.attemptNumber} ($client, ${currentPlan.downloaderMode}) failed: ${err.message}")

            val partBytes = TempCacheSweeper.findResumablePartBytes(probeFile)
            val hadBytes = partBytes > 0L || lastPercent > 0
            val diagnosis = SmartDownloadExecutor.classifyDownloadError(
                errorText = errSummary,
                hadDownloadedBytes = hadBytes,
                usedAria2OrParallel = currentPlan.downloaderMode == SmartDownloaderMode.ARIA2C_MULTI ||
                    currentPlan.streamCount > 2,
            )

            if (diagnosis == DownloadErrorDiagnosis.FATAL_NO_RETRY) {
                TempCacheSweeper.cleanupDownloadWorkDirPartials(outputDir, listOf("raw_audio_"))
                val friendly = SmartDownloadExecutor.buildPlaylistAccessErrorMessage(errSummary, url)
                throw if (friendly != null) IllegalStateException(friendly, err) else err
            }

            if (!autoResumeEnabled) {
                if (partBytes > 0L) {
                    throw ResumableDownloadException(
                        partialOutputPath = outputDir.absolutePath,
                        lastProgressPercent = lastPercent,
                        message = err.message ?: "Audio download interrupted",
                        cause = err,
                    )
                }
                TempCacheSweeper.cleanupDownloadWorkDirPartials(outputDir, listOf("raw_audio_"))
                throw err
            }

            val nextPlan = SmartDownloadExecutor.planNextRecoveryStep(currentPlan, diagnosis)
            if (nextPlan == null) {
                if (partBytes > 0L) {
                    throw ResumableDownloadException(
                        partialOutputPath = outputDir.absolutePath,
                        lastProgressPercent = lastPercent,
                        message = err.message ?: "Audio download failed after ${SmartDownloadExecutor.MAX_ATTEMPTS} attempts",
                        cause = err,
                    )
                }
                TempCacheSweeper.cleanupDownloadWorkDirPartials(outputDir, listOf("raw_audio_"))
                throw lastError ?: IllegalStateException("Failed to download audio track on phone network.")
            }

            if (isYt && (diagnosis == DownloadErrorDiagnosis.EXPIRED_SIGNED_URL || partBytes == 0L)) {
                clientIdx = (clientIdx + 1) % clients.size
                if (clientIdx == 0 && selIdx < selectors.lastIndex) {
                    selIdx++
                }
            } else if (!isYt && errSummary.contains("requested format is not available", ignoreCase = true) && selIdx < selectors.lastIndex) {
                selIdx++
            }
            nextPlan.diagnosisReason?.let { reason ->
                AppLogger.i(TAG, "[Auto-Resume Audio] $reason (next attempt=${nextPlan.attemptNumber}/${SmartDownloadExecutor.MAX_ATTEMPTS})")
                onRecoveryStatus?.invoke(reason)
            }
            currentPlan = nextPlan
        }
        TempCacheSweeper.cleanupDownloadWorkDirPartials(outputDir, listOf("raw_audio_"))
        throw lastError ?: IllegalStateException("Failed to download audio track on phone network.")
    }

    /**
     * Extracts a single video frame JPEG from a remote video URL using LoopbackMediaProxy + libffmpeg.so
     * when no static thumbnail URL is available (used for music track cover art).
     */
    suspend fun extractFirstFrameFromRemoteStream(
        context: Context,
        videoUrl: String?,
        headers: Map<String, String>,
        destJpegFile: File,
    ): Boolean = withContext(Dispatchers.IO) {
        if (videoUrl.isNullOrBlank() || !videoUrl.startsWith("http")) return@withContext false
        runCatching {
            LoopbackMediaProxy(headers).use { proxy ->
                destJpegFile.parentFile?.mkdirs()
                if (destJpegFile.exists()) destJpegFile.delete()
                val proxied = proxy.proxiedUrl(videoUrl)
                val proc = startFfmpegProcess(
                    context,
                    listOf(
                        "-nostdin", "-y", "-hide_banner", "-loglevel", "warning",
                        "-ss", "1",
                        "-i", proxied,
                        "-vframes", "1",
                        "-q:v", "2",
                        destJpegFile.absolutePath,
                    ),
                )
                proc.inputStream.bufferedReader().readText()
                val rc = proc.waitFor()
                rc == 0 && destJpegFile.exists() && destJpegFile.length() > 0L
            }
        }.getOrDefault(false)
    }

    /**
     * Packages a downloaded audio file with embedded cover art (JPEG) and music player metadata
     * (title, artist, album, year, source comment) so Android music players display artwork & info.
     * Supports Opus/Ogg (Vorbis METADATA_BLOCK_PICTURE), FLAC/M4A/MP3 (attached_pic), and transcodes
     * WAV or muxed video containers cleanly.
     */
    suspend fun packageAudioWithCoverAndTags(
        context: Context,
        rawAudioFile: File,
        coverJpegFile: File?,
        outputDir: File,
        baseFileName: String,
        title: String,
        artist: String?,
        album: String?,
        year: String?,
        sourceUrl: String,
        preferMp3: Boolean = false,
        preferOpus: Boolean = false,
    ): File = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        val hasCover = coverJpegFile != null && coverJpegFile.exists() && coverJpegFile.length() > 0L
        val rawExt = rawAudioFile.extension.lowercase()
        val cleanComment = "Downloaded via SUBCOLAB ($sourceUrl)".take(180)
        val cleanAlbum = album?.takeIf { it.isNotBlank() } ?: "SUBCOLAB"

        fun runFfmpegCmd(args: List<String>, targetOut: File): Boolean {
            if (targetOut.exists()) targetOut.delete()
            val proc = startFfmpegProcess(context, args)
            val log = proc.inputStream.bufferedReader().readText()
            val rc = proc.waitFor()
            if (rc != 0 || !targetOut.exists() || targetOut.length() == 0L) {
                runCatching { targetOut.delete() }
                AppLogger.w(TAG, "FFmpeg audio package rc=$rc for ${targetOut.name}: ${log.takeLast(300)}")
                return false
            }
            return true
        }

        // Case 0: Explicit MP3 preference requested -> encode 320k MP3 with ID3v2.3 cover art
        if (preferMp3 && rawExt != "mp3") {
            val mp3Out = File(outputDir, "$baseFileName.mp3")
            val mp3MetaArgs = buildList {
                add("-metadata"); add("title=$title")
                if (!artist.isNullOrBlank()) { add("-metadata"); add("artist=$artist") }
                add("-metadata"); add("album=$cleanAlbum")
                if (!year.isNullOrBlank()) { add("-metadata"); add("date=$year") }
                add("-metadata"); add("comment=$cleanComment")
            }
            if (hasCover) {
                val mp3CoverArgs = buildList {
                    add("-nostdin"); add("-y"); add("-hide_banner"); add("-loglevel"); add("warning")
                    add("-i"); add(rawAudioFile.absolutePath)
                    add("-i"); add(coverJpegFile!!.absolutePath)
                    add("-map"); add("0:a:0")
                    add("-map"); add("1:v:0")
                    addAll(listOf("-c:a", "libmp3lame", "-b:a", "320k", "-c:v", "mjpeg", "-disposition:v:0", "attached_pic"))
                    addAll(listOf("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)", "-id3v2_version", "3"))
                    addAll(mp3MetaArgs)
                    add(mp3Out.absolutePath)
                }
                if (runFfmpegCmd(mp3CoverArgs, mp3Out)) {
                    return@withContext mp3Out
                }
            }
            val mp3PlainArgs = buildList {
                add("-nostdin"); add("-y"); add("-hide_banner"); add("-loglevel"); add("warning")
                add("-i"); add(rawAudioFile.absolutePath)
                add("-map"); add("0:a:0")
                addAll(listOf("-c:a", "libmp3lame", "-b:a", "320k", "-id3v2_version", "3"))
                addAll(mp3MetaArgs)
                add(mp3Out.absolutePath)
            }
            if (runFfmpegCmd(mp3PlainArgs, mp3Out)) {
                return@withContext mp3Out
            }
        }

        // Case 0b: Explicit Opus preference when source isn't already WebM/Opus/Ogg -> encode 192k Ogg Opus
        if (preferOpus && rawExt !in setOf("webm", "opus", "ogg", "oga")) {
            val outOpus = File(outputDir, "$baseFileName.opus")
            val metaFile = File(outputDir, "${baseFileName}_opus_meta.txt")
            try {
                val picB64 = if (hasCover) {
                    val bytes = coverJpegFile!!.readBytes()
                    val (w, h) = ThumbnailHelper.decodeJpegDimensions(coverJpegFile)
                    buildFlacPictureBlockBase64(bytes, w, h)
                } else null
                metaFile.writeText(
                    buildFfmetadataContent(title, artist, cleanAlbum, year, cleanComment, picB64),
                    Charsets.UTF_8,
                )
                val opusEncodeArgs = buildList {
                    addAll(
                        listOf(
                            "-nostdin", "-y", "-hide_banner", "-loglevel", "warning",
                            "-i", rawAudioFile.absolutePath,
                            "-f", "ffmetadata", "-i", metaFile.absolutePath,
                            "-map", "0:a:0",
                            "-map_metadata", "1",
                            "-map_metadata:s:a", "1:s:0",
                            "-metadata:s:a:0", "title=$title",
                            "-metadata:s:a:0", "album=$cleanAlbum",
                            "-metadata:s:a:0", "comment=$cleanComment",
                        ),
                    )
                    if (!artist.isNullOrBlank()) {
                        add("-metadata:s:a:0"); add("artist=$artist")
                    }
                    if (!year.isNullOrBlank()) {
                        add("-metadata:s:a:0"); add("date=$year")
                    }
                    addAll(listOf("-c:a", "libopus", "-b:a", "192k", outOpus.absolutePath))
                }
                if (runFfmpegCmd(opusEncodeArgs, outOpus)) {
                    return@withContext outOpus
                }
            } finally {
                runCatching { metaFile.delete() }
            }
        }

        // Case 1: WebM/Opus/Ogg -> remux into Ogg Opus (.opus) with Xiph METADATA_BLOCK_PICTURE
        if (rawExt in setOf("webm", "opus", "ogg", "oga")) {
            val outOpus = File(outputDir, "$baseFileName.opus")
            val metaFile = File(outputDir, "${baseFileName}_meta.txt")
            try {
                val picB64 = if (hasCover) {
                    val bytes = coverJpegFile!!.readBytes()
                    val (w, h) = ThumbnailHelper.decodeJpegDimensions(coverJpegFile)
                    buildFlacPictureBlockBase64(bytes, w, h)
                } else null
                metaFile.writeText(
                    buildFfmetadataContent(title, artist, cleanAlbum, year, cleanComment, picB64),
                    Charsets.UTF_8,
                )
                val opusArgs = buildList {
                    addAll(
                        listOf(
                            "-nostdin", "-y", "-hide_banner", "-loglevel", "warning",
                            "-i", rawAudioFile.absolutePath,
                            "-f", "ffmetadata", "-i", metaFile.absolutePath,
                            "-map", "0:a:0",
                            "-map_metadata", "1",
                            "-map_metadata:s:a", "1:s:0",
                            "-metadata:s:a:0", "title=$title",
                            "-metadata:s:a:0", "album=$cleanAlbum",
                            "-metadata:s:a:0", "comment=$cleanComment",
                        ),
                    )
                    if (!artist.isNullOrBlank()) {
                        add("-metadata:s:a:0"); add("artist=$artist")
                    }
                    if (!year.isNullOrBlank()) {
                        add("-metadata:s:a:0"); add("date=$year")
                    }
                    addAll(listOf("-c:a", "copy", outOpus.absolutePath))
                }
                if (runFfmpegCmd(opusArgs, outOpus)) {
                    return@withContext outOpus
                }
            } finally {
                runCatching { metaFile.delete() }
            }
        }

        // Case 2: Standard taggable containers (FLAC / M4A / MP3)
        val preferredExt = when (rawExt) {
            "flac" -> "flac"
            "m4a", "aac", "mp4" -> "m4a"
            "mp3" -> "mp3"
            else -> "flac" // WAV, muxed video fallback, etc. -> lossless FLAC with cover art!
        }
        val targetOut = File(outputDir, "$baseFileName.$preferredExt")
        val useCopyCodec = rawExt in setOf("flac", "m4a", "aac", "mp3")
        val codecArgs = if (useCopyCodec) listOf("-c:a", "copy") else listOf("-c:a", "flac")
        val metaArgs = buildList {
            add("-metadata"); add("title=$title")
            if (!artist.isNullOrBlank()) { add("-metadata"); add("artist=$artist") }
            add("-metadata"); add("album=$cleanAlbum")
            if (!year.isNullOrBlank()) { add("-metadata"); add("date=$year") }
            add("-metadata"); add("comment=$cleanComment")
        }

        if (hasCover) {
            val coverArgs = buildList {
                add("-nostdin"); add("-y"); add("-hide_banner"); add("-loglevel"); add("warning")
                add("-i"); add(rawAudioFile.absolutePath)
                add("-i"); add(coverJpegFile!!.absolutePath)
                add("-map"); add("0:a:0")
                add("-map"); add("1:v:0")
                addAll(codecArgs)
                addAll(listOf("-c:v", "mjpeg", "-disposition:v:0", "attached_pic"))
                addAll(listOf("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)"))
                if (preferredExt == "mp3") {
                    addAll(listOf("-id3v2_version", "3"))
                }
                addAll(metaArgs)
                add(targetOut.absolutePath)
            }
            if (runFfmpegCmd(coverArgs, targetOut)) {
                return@withContext targetOut
            }
        }

        // Fallback: package without attached_pic (or convert to M4A with cover art if FLAC failed)
        if (hasCover && preferredExt != "m4a") {
            val m4aOut = File(outputDir, "$baseFileName.m4a")
            val m4aArgs = buildList {
                add("-nostdin"); add("-y"); add("-hide_banner"); add("-loglevel"); add("warning")
                add("-i"); add(rawAudioFile.absolutePath)
                add("-i"); add(coverJpegFile!!.absolutePath)
                add("-map"); add("0:a:0")
                add("-map"); add("1:v:0")
                addAll(listOf("-c:a", "aac", "-b:a", "256k", "-c:v", "mjpeg", "-disposition:v:0", "attached_pic"))
                addAll(metaArgs)
                add(m4aOut.absolutePath)
            }
            if (runFfmpegCmd(m4aArgs, m4aOut)) {
                return@withContext m4aOut
            }
        }

        val plainArgs = buildList {
            add("-nostdin"); add("-y"); add("-hide_banner"); add("-loglevel"); add("warning")
            add("-i"); add(rawAudioFile.absolutePath)
            add("-map"); add("0:a:0")
            addAll(codecArgs)
            addAll(metaArgs)
            add(targetOut.absolutePath)
        }
        if (runFfmpegCmd(plainArgs, targetOut)) {
            return@withContext targetOut
        }
        rawAudioFile
    }

    suspend fun updateEmbeddedAudioTags(
        context: Context,
        uriString: String?,
        filePath: String?,
        ext: String,
        title: String,
        artist: String?,
        album: String?,
        year: String?,
        sourceUrl: String?,
        coverJpegFile: File?,
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanExt = ext.lowercase().trim()
        if (cleanExt !in setOf("mp3", "m4a", "mp4", "aac", "flac", "opus", "ogg", "oga")) {
            return@withContext false
        }
        val workDir = File(context.cacheDir, "retag_${System.nanoTime()}").apply { mkdirs() }
        try {
            val srcFile = File(workDir, "input.$cleanExt")
            val copied = runCatching {
                val direct = filePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                if (direct != null) {
                    direct.copyTo(srcFile, overwrite = true)
                    true
                } else {
                    val uri = uriString?.takeIf { it.isNotBlank() }?.let { android.net.Uri.parse(it) } ?: return@runCatching false
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        srcFile.outputStream().use { out -> input.copyTo(out) }
                    } ?: return@runCatching false
                    srcFile.exists() && srcFile.length() > 0L
                }
            }.getOrDefault(false)
            if (!copied) return@withContext false

            val retagged = packageAudioWithCoverAndTags(
                context = context,
                rawAudioFile = srcFile,
                coverJpegFile = coverJpegFile?.takeIf { it.exists() && it.length() > 0L },
                outputDir = workDir,
                baseFileName = "retagged",
                title = title,
                artist = artist,
                album = album,
                year = year,
                sourceUrl = sourceUrl.orEmpty(),
                preferMp3 = false,
            )
            if (retagged == srcFile || !retagged.exists() || retagged.length() == 0L) {
                return@withContext false
            }

            var wrote = false
            val directDest = filePath?.let { File(it) }
            if (directDest != null && directDest.exists() && directDest.canWrite()) {
                wrote = runCatching {
                    retagged.copyTo(directDest, overwrite = true)
                    true
                }.getOrDefault(false)
            }
            if (!wrote && !uriString.isNullOrBlank()) {
                val uri = runCatching { android.net.Uri.parse(uriString) }.getOrNull()
                if (uri?.scheme == "content") {
                    wrote = runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                            retagged.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: return@runCatching false
                        true
                    }.getOrDefault(false)
                }
            }
            wrote
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            AppLogger.w(TAG, "Embedded audio tag update skipped: ${err.message}")
            false
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    fun cancelProcess(processId: String) {
        val idsToKill = activeYtdlpIdsByKey.remove(processId)?.toList().orEmpty()
        idsToKill.forEach { actualId ->
            runCatching { YoutubeDL.getInstance().destroyProcessById(actualId) }
        }
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }

        val procsToKill = activeNativeProcsByKey.remove(processId)?.toList().orEmpty()
        procsToKill.forEach { proc ->
            runCatching { proc.destroyForcibly() }
        }
    }

    fun cancelAllActiveProcesses() {
        val keys = (activeYtdlpIdsByKey.keys + activeNativeProcsByKey.keys).toSet()
        keys.forEach { key -> cancelProcess(key) }
    }
}
