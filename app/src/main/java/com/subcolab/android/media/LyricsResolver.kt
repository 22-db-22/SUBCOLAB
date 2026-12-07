package com.subcolab.android.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Xml
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.StructuredMusicCue
import com.subcolab.android.model.SubtitleCue
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.SubtitleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ExtractedTrackQuery(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Int = 0,
)

data class OnlineLyricsFetchResult(
    val found: Boolean,
    val plainLyrics: String = "",
    val syncedLrc: String? = null,
    val sourceLabel: String? = null,
    val cachedFilePath: String? = null,
)

object LyricsResolver {

    private const val TAG = "LyricsResolver"
    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    fun cacheDir(context: Context): File =
        File(AppPrivateStateStore.privateRootDir(context), "lyrics_cache").apply {
            mkdirs()
            AppPrivateStateStore.ensureNomedia(this)
        }

    fun trackCacheKey(track: AudioTrackItem): String {
        val raw = track.packId?.takeIf { it.isNotBlank() } ?: track.uriString.ifBlank { track.id }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .take(16)
            .joinToString("") { "%02x".format(it) }
        return "tr_$digest"
    }

    private fun sidecarFileWithExt(track: AudioTrackItem, ext: String): File? {
        val rawPath = track.filePath?.takeIf { it.isNotBlank() }
            ?: runCatching { Uri.parse(track.uriString) }
                .getOrNull()
                ?.takeIf { it.scheme == "file" }
                ?.path
            ?: return null
        val audioFile = File(rawPath)
        val parent = audioFile.parentFile ?: return null
        val base = audioFile.nameWithoutExtension.takeIf { it.isNotBlank() } ?: return null
        return File(parent, "$base.$ext")
    }

    private fun trackDeletedMarkerFile(context: Context, track: AudioTrackItem): File =
        File(cacheDir(context), "${trackCacheKey(track)}.deleted")

    private fun clearDeletedMarker(context: Context, track: AudioTrackItem) {
        val marker = trackDeletedMarkerFile(context, track)
        if (marker.exists()) {
            runCatching { marker.delete() }
        }
    }

    private fun readUtf8FileIfNonBlank(file: File?): String? {
        if (file == null || !file.exists() || file.length() == 0L) return null
        return runCatching {
            file.readText(Charsets.UTF_8)
                .removePrefix("\uFEFF")
                .trim()
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun writeCacheTxt(context: Context, track: AudioTrackItem, suffix: String, content: String): File {
        clearDeletedMarker(context, track)
        val clean = content.trim()
        val file = File(cacheDir(context), "${trackCacheKey(track)}$suffix.txt")
        file.writeText(clean, Charsets.UTF_8)
        return file
    }

    private fun writeCacheLrc(context: Context, track: AudioTrackItem, lrcContent: String): File {
        clearDeletedMarker(context, track)
        val clean = lrcContent.trim()
        val file = File(cacheDir(context), "${trackCacheKey(track)}.lrc")
        file.writeText(clean, Charsets.UTF_8)
        return file
    }

    private fun writeCacheSrt(context: Context, track: AudioTrackItem, suffix: String, srtContent: String): File {
        clearDeletedMarker(context, track)
        val clean = srtContent.trim()
        val file = File(cacheDir(context), "${trackCacheKey(track)}$suffix.srt")
        file.writeText(clean, Charsets.UTF_8)
        return file
    }

    private fun withInterleavedIfMultiVariant(
        rawVariants: Map<LyricsVariant, List<LyricsLine>>,
    ): LinkedHashMap<LyricsVariant, List<LyricsLine>> {
        val out = LinkedHashMap<LyricsVariant, List<LyricsLine>>()
        val singleCount = rawVariants.keys.count { it != LyricsVariant.ALL_INTERLEAVED }
        if (singleCount >= 2) {
            val base = rawVariants[LyricsVariant.ORIGINAL]
                ?: rawVariants[LyricsVariant.ENGLISH_TRANSLATION]
                ?: rawVariants.values.firstOrNull { it.isNotEmpty() }
            if (!base.isNullOrEmpty()) {
                out[LyricsVariant.ALL_INTERLEAVED] = base
            }
        }
        listOf(
            LyricsVariant.ORIGINAL,
            LyricsVariant.ENGLISH_TRANSLATION,
            LyricsVariant.ENGLISH_TRANSLITERATION,
        ).forEach { v ->
            rawVariants[v]?.takeIf { it.isNotEmpty() }?.let { out[v] = it }
        }
        return out
    }

    suspend fun loadTrackLyrics(
        context: Context,
        track: AudioTrackItem,
    ): TrackLyricsState = withContext(Dispatchers.IO) {
        val key = trackCacheKey(track)
        val dir = cacheDir(context)
        if (File(dir, "$key.deleted").exists()) {
            return@withContext TrackLyricsState(trackId = track.id)
        }
        val rawVariantMap = LinkedHashMap<LyricsVariant, List<LyricsLine>>()

        // 1. Check cached Whisper 3-variant timed .srt files first, falling back to plain .txt
        fun loadWhisperVariant(suffix: String): List<LyricsLine> {
            val srtFile = File(dir, "${key}${suffix}.srt")
            if (srtFile.exists() && srtFile.length() > 0L) {
                val srtLines = SubtitleManager.loadLyricsFromFile(srtFile)
                if (srtLines.isNotEmpty()) return srtLines
            }
            val txt = readUtf8FileIfNonBlank(File(dir, "${key}${suffix}.txt")) ?: return emptyList()
            return parsePlainOrTimedLines(txt)
        }

        loadWhisperVariant("_orig").takeIf { it.isNotEmpty() }?.let {
            rawVariantMap[LyricsVariant.ORIGINAL] = it
        }
        loadWhisperVariant("_en").takeIf { it.isNotEmpty() }?.let {
            rawVariantMap[LyricsVariant.ENGLISH_TRANSLATION] = it
        }
        loadWhisperVariant("_translit").takeIf { it.isNotEmpty() }?.let {
            rawVariantMap[LyricsVariant.ENGLISH_TRANSLITERATION] = it
        }

        if (rawVariantMap.isNotEmpty()) {
            val variantMap = withInterleavedIfMultiVariant(rawVariantMap)
            val defaultVar = when {
                variantMap.containsKey(LyricsVariant.ALL_INTERLEAVED) -> LyricsVariant.ALL_INTERLEAVED
                variantMap.containsKey(LyricsVariant.ORIGINAL) -> LyricsVariant.ORIGINAL
                variantMap.containsKey(LyricsVariant.ENGLISH_TRANSLATION) -> LyricsVariant.ENGLISH_TRANSLATION
                else -> variantMap.keys.first()
            }
            return@withContext TrackLyricsState(
                trackId = track.id,
                sourceLabel = "Whisper AI (Cached)",
                activeVariant = defaultVar,
                variantLines = variantMap,
            )
        }

        // 2. Check cached or sidecar timed .lrc files before untimed .txt
        val sidecarLrc = sidecarFileWithExt(track, "lrc")
        val cachedLrc = File(dir, "$key.lrc")
        val localLrcRaw = readUtf8FileIfNonBlank(sidecarLrc) ?: readUtf8FileIfNonBlank(cachedLrc)
        if (localLrcRaw != null) {
            val timedLines = parseLrcTimestampsToLyricsLines(localLrcRaw)
            if (timedLines.isNotEmpty()) {
                return@withContext TrackLyricsState(
                    trackId = track.id,
                    sourceLabel = if (sidecarLrc?.exists() == true) "Synced .lrc" else "Synced Lyrics (Cached)",
                    activeVariant = LyricsVariant.ORIGINAL,
                    variantLines = mapOf(LyricsVariant.ORIGINAL to timedLines),
                )
            }
        }

        // 3. Check sidecar [AudioFileName].txt or cached .txt
        val sidecarTxt = sidecarFileWithExt(track, "txt")
        val cachedPlainFile = File(dir, "$key.txt")
        val localPlain = readUtf8FileIfNonBlank(sidecarTxt) ?: readUtf8FileIfNonBlank(cachedPlainFile)
        if (localPlain != null) {
            val lines = parsePlainOrTimedLines(localPlain)
            if (lines.isNotEmpty()) {
                return@withContext TrackLyricsState(
                    trackId = track.id,
                    sourceLabel = if (sidecarTxt?.exists() == true) "Local .txt" else "Cached .txt",
                    activeVariant = LyricsVariant.ORIGINAL,
                    variantLines = mapOf(LyricsVariant.ORIGINAL to lines),
                )
            }
        }

        // 4. Check downloaded SUBCOLAB subtitle file (if .srt / .txt attached to track)
        val subFile = track.lyricsPath?.takeIf { it.isNotBlank() }?.let { File(it) }
        if (subFile != null && subFile.exists() && subFile.length() > 0L) {
            val subLines = SubtitleManager.loadLyricsFromFile(subFile)
            if (subLines.isNotEmpty()) {
                return@withContext TrackLyricsState(
                    trackId = track.id,
                    sourceLabel = "Embedded / Video Subtitles",
                    activeVariant = LyricsVariant.ORIGINAL,
                    variantLines = mapOf(LyricsVariant.ORIGINAL to subLines),
                )
            }
        }

        // 5. Check embedded metadata tags (ID3 USLT, Vorbis LYRICS, M4A lyrics via libffmpeg.so)
        val embedded = extractEmbeddedLyricsTag(context, track)
        if (!embedded.isNullOrBlank()) {
            val lines = parsePlainOrTimedLines(embedded)
            if (lines.isNotEmpty()) {
                writeCacheTxt(context, track, "", embedded)
                return@withContext TrackLyricsState(
                    trackId = track.id,
                    sourceLabel = "Embedded Audio Tag",
                    activeVariant = LyricsVariant.ORIGINAL,
                    variantLines = mapOf(LyricsVariant.ORIGINAL to lines),
                )
            }
        }

        TrackLyricsState(trackId = track.id)
    }

    suspend fun searchLyricsOnline(
        context: Context,
        track: AudioTrackItem,
        overrideTitle: String? = null,
        overrideArtist: String? = null,
    ): OnlineLyricsFetchResult = withContext(Dispatchers.IO) {
        val inferred = resolveQueryMetadata(context, track)
        val title = cleanQueryTitle(overrideTitle?.trim()?.takeIf { it.isNotBlank() } ?: inferred.title)
        val artist = (overrideArtist?.trim()?.takeIf { it.isNotBlank() } ?: inferred.artist).trim()
        val album = inferred.album.trim()
        val durationSec = inferred.durationSec

        if (title.isBlank()) {
            return@withContext OnlineLyricsFetchResult(found = false)
        }

        // Step 1: LRCLIB (/api/get then /api/search) - supports synced LRC timestamps + plain lyrics
        val lrclibGet = queryLrclibGetDetailed(title = title, artist = artist, album = album, durationSec = durationSec)
        if (lrclibGet != null && (!lrclibGet.first.isNullOrBlank() || !lrclibGet.second.isNullOrBlank())) {
            val synced = lrclibGet.first?.takeIf { parseLrcTimestampsToLyricsLines(it).isNotEmpty() }
            val plain = lrclibGet.second?.takeIf { it.isNotBlank() }
                ?: stripTimestampsToPlainText(synced.orEmpty())
            val cached = writeCacheTxt(context, track, "", plain)
            if (!synced.isNullOrBlank()) {
                writeCacheLrc(context, track, synced)
            }
            return@withContext OnlineLyricsFetchResult(
                found = true,
                plainLyrics = plain,
                syncedLrc = synced,
                sourceLabel = if (!synced.isNullOrBlank()) "LRCLIB (Synced)" else "LRCLIB",
                cachedFilePath = cached.absolutePath,
            )
        }

        val lrclibSearch = queryLrclibSearchDetailed(title = title, artist = artist)
        if (lrclibSearch != null && (!lrclibSearch.first.isNullOrBlank() || !lrclibSearch.second.isNullOrBlank())) {
            val synced = lrclibSearch.first?.takeIf { parseLrcTimestampsToLyricsLines(it).isNotEmpty() }
            val plain = lrclibSearch.second?.takeIf { it.isNotBlank() }
                ?: stripTimestampsToPlainText(synced.orEmpty())
            val cached = writeCacheTxt(context, track, "", plain)
            if (!synced.isNullOrBlank()) {
                writeCacheLrc(context, track, synced)
            }
            return@withContext OnlineLyricsFetchResult(
                found = true,
                plainLyrics = plain,
                syncedLrc = synced,
                sourceLabel = if (!synced.isNullOrBlank()) "LRCLIB Search (Synced)" else "LRCLIB Search",
                cachedFilePath = cached.absolutePath,
            )
        }

        // Step 2: Lyrics.ovh (requires artist + title)
        if (artist.isNotBlank()) {
            val ovh = queryLyricsOvh(artist = artist, title = title)
            if (!ovh.isNullOrBlank()) {
                val cached = writeCacheTxt(context, track, "", ovh)
                return@withContext OnlineLyricsFetchResult(
                    found = true,
                    plainLyrics = ovh,
                    sourceLabel = "Lyrics.ovh",
                    cachedFilePath = cached.absolutePath,
                )
            }
        }

        // Step 3: ChartLyrics XML API
        if (artist.isNotBlank()) {
            val chart = queryChartLyrics(artist = artist, title = title)
            if (!chart.isNullOrBlank()) {
                val cached = writeCacheTxt(context, track, "", chart)
                return@withContext OnlineLyricsFetchResult(
                    found = true,
                    plainLyrics = chart,
                    sourceLabel = "ChartLyrics",
                    cachedFilePath = cached.absolutePath,
                )
            }
        }

        OnlineLyricsFetchResult(found = false)
    }

    fun saveWhisperLyricsCues(
        context: Context,
        track: AudioTrackItem,
        origCues: List<SubtitleCue>,
        enCues: List<SubtitleCue>,
        translitCues: List<SubtitleCue>,
    ): Map<LyricsVariant, List<LyricsLine>> {
        val rawOut = LinkedHashMap<LyricsVariant, List<LyricsLine>>()
        if (origCues.isNotEmpty()) {
            writeCacheSrt(context, track, "_orig", SubtitleManager.buildSrtContentFromCues(origCues))
            val plainOrig = origCues.joinToString("\n") { it.text.trim() }.trim()
            if (plainOrig.isNotBlank()) writeCacheTxt(context, track, "_orig", plainOrig)
            rawOut[LyricsVariant.ORIGINAL] = origCues.map {
                LyricsLine(startMs = it.startMs, endMs = it.endMs, text = it.text.trim())
            }
        }
        if (enCues.isNotEmpty()) {
            writeCacheSrt(context, track, "_en", SubtitleManager.buildSrtContentFromCues(enCues))
            val plainEn = enCues.joinToString("\n") { it.text.trim() }.trim()
            if (plainEn.isNotBlank()) writeCacheTxt(context, track, "_en", plainEn)
            rawOut[LyricsVariant.ENGLISH_TRANSLATION] = enCues.map {
                LyricsLine(startMs = it.startMs, endMs = it.endMs, text = it.text.trim())
            }
        }
        if (translitCues.isNotEmpty()) {
            writeCacheSrt(context, track, "_translit", SubtitleManager.buildSrtContentFromCues(translitCues))
            val plainTr = translitCues.joinToString("\n") { it.text.trim() }.trim()
            if (plainTr.isNotBlank()) writeCacheTxt(context, track, "_translit", plainTr)
            rawOut[LyricsVariant.ENGLISH_TRANSLITERATION] = translitCues.map {
                LyricsLine(startMs = it.startMs, endMs = it.endMs, text = it.text.trim())
            }
        }

        val defaultTxt = origCues.ifEmpty { enCues.ifEmpty { translitCues } }
            .joinToString("\n") { it.text.trim() }
            .trim()
        if (defaultTxt.isNotBlank()) {
            writeCacheTxt(context, track, "", defaultTxt)
        }
        return withInterleavedIfMultiVariant(rawOut)
    }

    fun saveStructuredMusicLyricsCues(
        context: Context,
        track: AudioTrackItem,
        cues: List<StructuredMusicCue>,
    ): Map<LyricsVariant, List<LyricsLine>> {
        val origCues = ArrayList<SubtitleCue>(cues.size)
        val enCues = ArrayList<SubtitleCue>(cues.size)
        val translitCues = ArrayList<SubtitleCue>(cues.size)
        for (cue in cues) {
            val origTxt = cue.original.trim()
            if (origTxt.isNotBlank()) {
                origCues.add(
                    SubtitleCue(
                        index = origCues.size + 1,
                        startMs = cue.startMs,
                        endMs = cue.endMs,
                        text = origTxt,
                    ),
                )
            }
            val enTxt = cue.english.trim()
            if (enTxt.isNotBlank()) {
                enCues.add(
                    SubtitleCue(
                        index = enCues.size + 1,
                        startMs = cue.startMs,
                        endMs = cue.endMs,
                        text = enTxt,
                    ),
                )
            }
            val trTxt = cue.transliteration.trim()
            if (trTxt.isNotBlank()) {
                translitCues.add(
                    SubtitleCue(
                        index = translitCues.size + 1,
                        startMs = cue.startMs,
                        endMs = cue.endMs,
                        text = trTxt,
                    ),
                )
            }
        }
        return saveWhisperLyricsCues(
            context = context,
            track = track,
            origCues = origCues,
            enCues = enCues,
            translitCues = translitCues,
        )
    }

    fun saveWhisperLyricsVariants(
        context: Context,
        track: AudioTrackItem,
        origText: String?,
        enText: String?,
        translitText: String?,
    ): Map<LyricsVariant, List<LyricsLine>> {
        val rawOut = LinkedHashMap<LyricsVariant, List<LyricsLine>>()
        val cleanOrig = origText?.trim().orEmpty()
        val cleanEn = enText?.trim().orEmpty()
        val cleanTranslit = translitText?.trim().orEmpty()

        if (cleanOrig.isNotBlank()) {
            writeCacheTxt(context, track, "_orig", cleanOrig)
            rawOut[LyricsVariant.ORIGINAL] = SubtitleManager.parsePlainTextToLyricsLines(cleanOrig)
        }
        if (cleanEn.isNotBlank()) {
            writeCacheTxt(context, track, "_en", cleanEn)
            rawOut[LyricsVariant.ENGLISH_TRANSLATION] = SubtitleManager.parsePlainTextToLyricsLines(cleanEn)
        }
        if (cleanTranslit.isNotBlank()) {
            writeCacheTxt(context, track, "_translit", cleanTranslit)
            rawOut[LyricsVariant.ENGLISH_TRANSLITERATION] = SubtitleManager.parsePlainTextToLyricsLines(cleanTranslit)
        }

        val defaultTxt = cleanOrig.ifBlank { cleanEn }.ifBlank { cleanTranslit }
        if (defaultTxt.isNotBlank()) {
            writeCacheTxt(context, track, "", defaultTxt)
        }
        return withInterleavedIfMultiVariant(rawOut)
    }

    suspend fun deleteTrackLyrics(
        context: Context,
        track: AudioTrackItem,
    ): TrackLyricsState = withContext(Dispatchers.IO) {
        val key = trackCacheKey(track)
        val dir = cacheDir(context)
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(key)) {
                runCatching { file.delete() }
            }
        }
        runCatching {
            trackDeletedMarkerFile(context, track).writeText("1", Charsets.UTF_8)
        }
        TrackLyricsState(trackId = track.id)
    }

    /**
     * Merges translated English + transliteration text into [originalLines] while strictly preserving
     * every original line's [LyricsLine.startMs] and [LyricsLine.endMs] timestamps unchanged.
     */
    fun mergeTranslatedLinesPreservingTimestamps(
        originalLines: List<LyricsLine>,
        enrichedByIdx: Map<Int, Pair<String, String>>,
    ): Triple<List<LyricsLine>, List<LyricsLine>, List<LyricsLine>> {
        if (originalLines.isEmpty()) {
            return Triple(emptyList(), emptyList(), emptyList())
        }
        val origOut = ArrayList<LyricsLine>(originalLines.size)
        val enOut = ArrayList<LyricsLine>(originalLines.size)
        val translitOut = ArrayList<LyricsLine>(originalLines.size)

        originalLines.forEachIndexed { idx, line ->
            val cleanOrig = line.text.trim()
            val pair = enrichedByIdx[idx]
            val enText = pair?.first?.trim().orEmpty().ifBlank { cleanOrig }
            val trText = pair?.second?.trim().orEmpty()

            origOut.add(LyricsLine(startMs = line.startMs, endMs = line.endMs, text = cleanOrig))
            enOut.add(LyricsLine(startMs = line.startMs, endMs = line.endMs, text = enText))
            if (trText.isNotBlank()) {
                translitOut.add(LyricsLine(startMs = line.startMs, endMs = line.endMs, text = trText))
            }
        }
        return Triple(origOut, enOut, translitOut)
    }

    fun saveLyricsVariantsPreservingTimestamps(
        context: Context,
        track: AudioTrackItem,
        origLines: List<LyricsLine>,
        enLines: List<LyricsLine>,
        translitLines: List<LyricsLine>,
    ): Map<LyricsVariant, List<LyricsLine>> {
        clearDeletedMarker(context, track)
        val key = trackCacheKey(track)
        val dir = cacheDir(context)
        val isTimed = origLines.any { it.startMs >= 0L }

        fun toSafeSrtCues(lines: List<LyricsLine>): List<SubtitleCue> {
            return lines.mapIndexedNotNull { idx, line ->
                val txt = line.text.trim()
                if (txt.isEmpty()) return@mapIndexedNotNull null
                val start = maxOf(0L, line.startMs)
                val end = maxOf(start + 200L, line.endMs)
                SubtitleCue(index = idx + 1, startMs = start, endMs = end, text = txt)
            }
        }

        if (isTimed) {
            if (origLines.isNotEmpty()) {
                writeCacheSrt(context, track, "_orig", SubtitleManager.buildSrtContentFromCues(toSafeSrtCues(origLines)))
            }
            if (enLines.isNotEmpty()) {
                writeCacheSrt(context, track, "_en", SubtitleManager.buildSrtContentFromCues(toSafeSrtCues(enLines)))
            }
            if (translitLines.isNotEmpty()) {
                writeCacheSrt(context, track, "_translit", SubtitleManager.buildSrtContentFromCues(toSafeSrtCues(translitLines)))
            }
        } else {
            listOf("_orig.srt", "_en.srt", "_translit.srt").forEach { suffix ->
                val stale = File(dir, "$key$suffix")
                if (stale.exists()) runCatching { stale.delete() }
            }
        }

        val rawOut = LinkedHashMap<LyricsVariant, List<LyricsLine>>()
        if (origLines.isNotEmpty()) {
            val plainOrig = origLines.joinToString("\n") { it.text.trim() }.trim()
            if (plainOrig.isNotBlank()) writeCacheTxt(context, track, "_orig", plainOrig)
            rawOut[LyricsVariant.ORIGINAL] = origLines
        }
        if (enLines.isNotEmpty()) {
            val plainEn = enLines.joinToString("\n") { it.text.trim() }.trim()
            if (plainEn.isNotBlank()) writeCacheTxt(context, track, "_en", plainEn)
            rawOut[LyricsVariant.ENGLISH_TRANSLATION] = enLines
        }
        if (translitLines.isNotEmpty()) {
            val plainTr = translitLines.joinToString("\n") { it.text.trim() }.trim()
            if (plainTr.isNotBlank()) writeCacheTxt(context, track, "_translit", plainTr)
            rawOut[LyricsVariant.ENGLISH_TRANSLITERATION] = translitLines
        }

        val defaultTxt = origLines.ifEmpty { enLines.ifEmpty { translitLines } }
            .joinToString("\n") { it.text.trim() }
            .trim()
        if (defaultTxt.isNotBlank()) {
            writeCacheTxt(context, track, "", defaultTxt)
        }
        return withInterleavedIfMultiVariant(rawOut)
    }

    suspend fun translateAndRomanizeViaGoogleGtx(
        lines: List<LyricsLine>,
        onProgress: ((String) -> Unit)? = null,
    ): Map<Int, Pair<String, String>> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<Int, Pair<String, String>>(lines.size)
        val batchSize = 10
        var offset = 0
        while (offset < lines.size) {
            ensureActive()
            val end = minOf(lines.size, offset + batchSize)
            onProgress?.invoke("Translating lines ${offset + 1}–$end of ${lines.size}...")
            val slice = (offset until end).map { idx ->
                idx to lines[idx].text.replace(Regex("\\s+"), " ").trim()
            }
            val joined = slice.joinToString("\n") { it.second }
            val batchTranslated = if (joined.isNotBlank() && joined.length <= 1200) {
                fetchGoogleGtxText(joined, "dt=t")?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
            } else null
            val batchRomanized = if (joined.isNotBlank() && joined.length <= 1200 && StreamExtractor.hasNonEnglishScript(joined)) {
                fetchGoogleGtxRomanization(joined)?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
            } else null

            val canUseBatchedEn = batchTranslated != null && batchTranslated.size == slice.size
            val canUseBatchedRm = batchRomanized != null && batchRomanized.size == slice.size

            slice.forEachIndexed { localIdx, (origIdx, rawLine) ->
                if (rawLine.isBlank()) {
                    result[origIdx] = "" to ""
                } else {
                    val hasNonAscii = rawLine.any { it.code > 127 }
                    val enText = if (!hasNonAscii) {
                        rawLine
                    } else if (canUseBatchedEn) {
                        batchTranslated!![localIdx]
                    } else {
                        fetchGoogleGtxText(rawLine, "dt=t") ?: rawLine
                    }
                    val rmText = if (!StreamExtractor.hasNonEnglishScript(rawLine)) {
                        ""
                    } else if (canUseBatchedRm) {
                        batchRomanized!![localIdx]
                    } else {
                        fetchGoogleGtxRomanization(rawLine).orEmpty()
                    }
                    result[origIdx] = enText to rmText
                }
            }
            offset = end
        }
        result
    }

    private fun fetchGoogleGtxText(text: String, dtParam: String): String? {
        return runCatching {
            val q = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=en&$dtParam&q=$q"
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "Mozilla/5.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseGoogleGtxTranslatedText(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private fun fetchGoogleGtxRomanization(text: String): String? {
        return runCatching {
            val q = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=en&dt=rm&q=$q"
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "Mozilla/5.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseGoogleGtxRomanizedText(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    internal fun parseGoogleGtxTranslatedText(rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonArray
            val segments = root.getOrNull(0)?.jsonArray ?: return@runCatching null
            val out = buildString {
                for (segEl in segments) {
                    val seg = segEl.jsonArray
                    val chunk = seg.getOrNull(0)?.jsonPrimitive?.contentOrNull
                    if (!chunk.isNullOrEmpty()) append(chunk)
                }
            }.trim()
            out.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    internal fun parseGoogleGtxRomanizedText(rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonArray
            val segments = root.getOrNull(0)?.jsonArray ?: return@runCatching null
            val parts = ArrayList<String>()
            for (segEl in segments) {
                val seg = segEl.jsonArray
                val srcRm = seg.getOrNull(3)?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val tgtRm = seg.getOrNull(2)?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val picked = srcRm ?: tgtRm
                if (!picked.isNullOrBlank()) parts.add(picked)
            }
            parts.joinToString("\n").trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun resolveQueryMetadata(context: Context, track: AudioTrackItem): ExtractedTrackQuery {
        var metaTitle = track.title.trim()
        var metaArtist = track.artist?.trim().orEmpty()
        var metaAlbum = track.album?.trim().orEmpty()
        var durationSec = (track.durationMs / 1000L).toInt().coerceAtLeast(0)

        if (metaArtist.isBlank() || durationSec <= 0) {
            val mmr = MediaMetadataRetriever()
            try {
                val uri = runCatching { Uri.parse(track.uriString) }.getOrNull()
                if (!track.filePath.isNullOrBlank() && File(track.filePath).exists()) {
                    mmr.setDataSource(track.filePath)
                } else if (uri != null && uri.scheme == "content") {
                    mmr.setDataSource(context, uri)
                } else if (uri?.path != null) {
                    mmr.setDataSource(uri.path)
                }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.takeIf { it.isNotBlank() }?.let { metaTitle = it }
                if (metaArtist.isBlank()) {
                    metaArtist = listOf(
                        MediaMetadataRetriever.METADATA_KEY_ARTIST,
                        MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                        MediaMetadataRetriever.METADATA_KEY_AUTHOR,
                    ).firstNotNullOfOrNull { k ->
                        mmr.extractMetadata(k)?.trim()?.takeIf { it.isNotBlank() }
                    }.orEmpty()
                }
                if (metaAlbum.isBlank()) {
                    metaAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.trim().orEmpty()
                }
                if (durationSec <= 0) {
                    durationSec = ((mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L) / 1000L).toInt().coerceAtLeast(0)
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { mmr.release() }
            }
        }

        val parsedFromTitle = parseArtistTitleFromFilename(metaTitle)
        val finalArtist: String
        val finalTitle: String
        if (metaArtist.isNotBlank() && !metaArtist.equals("SUBCOLAB", ignoreCase = true)) {
            finalArtist = metaArtist
            // If title still embeds "Artist - Song", strip leading artist prefix for cleaner API match
            finalTitle = if (parsedFromTitle.first.isNotBlank() &&
                parsedFromTitle.first.equals(metaArtist, ignoreCase = true)
            ) {
                parsedFromTitle.second
            } else {
                cleanQueryTitle(metaTitle)
            }
        } else if (parsedFromTitle.first.isNotBlank()) {
            finalArtist = parsedFromTitle.first
            finalTitle = parsedFromTitle.second
        } else {
            finalArtist = ""
            finalTitle = parsedFromTitle.second
        }

        val cleanAlbum = if (metaAlbum.equals("SUBCOLAB", ignoreCase = true)) "" else metaAlbum
        return ExtractedTrackQuery(
            title = finalTitle.ifBlank { cleanQueryTitle(track.title) },
            artist = finalArtist,
            album = cleanAlbum,
            durationSec = durationSec,
        )
    }

    private fun extractEmbeddedLyricsTag(context: Context, track: AudioTrackItem): String? {
        var tempCopy: File? = null
        return try {
            val inputPath = when {
                !track.filePath.isNullOrBlank() && File(track.filePath).exists() -> track.filePath
                else -> {
                    val uri = runCatching { Uri.parse(track.uriString) }.getOrNull() ?: return null
                    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        uri.path
                    } else if (uri.scheme == "content") {
                        val ext = track.ext.ifBlank { "tmp" }
                        val tmp = File(context.cacheDir, "lyrics_probe_${System.currentTimeMillis()}.$ext")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            tmp.outputStream().use { out -> input.copyTo(out) }
                        }
                        if (tmp.exists() && tmp.length() > 0L) {
                            tempCopy = tmp
                            tmp.absolutePath
                        } else null
                    } else null
                }
            } ?: return null

            val proc = StreamExtractor.startFfmpegProcess(
                context,
                listOf("-nostdin", "-v", "error", "-i", inputPath, "-f", "ffmetadata", "-"),
            )
            val stdout = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
            proc.waitFor()
            parseFfmetadataLyrics(stdout)
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Embedded lyrics probe skipped: ${t.message}")
            null
        } finally {
            tempCopy?.let { runCatching { it.delete() } }
        }
    }

    private fun queryLrclibGetDetailed(
        title: String,
        artist: String,
        album: String,
        durationSec: Int,
    ): Pair<String?, String?>? {
        if (artist.isBlank()) return null
        return runCatching {
            val sb = StringBuilder("https://lrclib.net/api/get?")
            sb.append("artist_name=").append(URLEncoder.encode(artist, "UTF-8"))
            sb.append("&track_name=").append(URLEncoder.encode(title, "UTF-8"))
            if (album.isNotBlank()) {
                sb.append("&album_name=").append(URLEncoder.encode(album, "UTF-8"))
            }
            if (durationSec > 0) {
                sb.append("&duration=").append(durationSec)
            }
            val req = Request.Builder()
                .url(sb.toString())
                .get()
                .header("User-Agent", "SUBCOLAB-Android/2.0 (https://github.com/22-db-22/SUBCOLAB)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                extractLrclibGetResult(body)
            }
        }.getOrNull()
    }

    private fun queryLrclibSearchDetailed(title: String, artist: String): Pair<String?, String?>? {
        return runCatching {
            val queryUrl = if (artist.isNotBlank()) {
                "https://lrclib.net/api/search?track_name=${URLEncoder.encode(title, "UTF-8")}&artist_name=${URLEncoder.encode(artist, "UTF-8")}"
            } else {
                "https://lrclib.net/api/search?q=${URLEncoder.encode(title, "UTF-8")}"
            }
            val req = Request.Builder()
                .url(queryUrl)
                .get()
                .header("User-Agent", "SUBCOLAB-Android/2.0 (https://github.com/22-db-22/SUBCOLAB)")
                .build()
            val firstTry = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else extractLrclibSearchResult(resp.body?.string().orEmpty())
            }
            if ((firstTry != null && (!firstTry.first.isNullOrBlank() || !firstTry.second.isNullOrBlank())) || artist.isBlank()) {
                return@runCatching firstTry
            }

            // Broaden query to combined `q=artist title` if strict field match returned nothing
            val broadUrl = "https://lrclib.net/api/search?q=${URLEncoder.encode("$artist $title", "UTF-8")}"
            val broadReq = Request.Builder()
                .url(broadUrl)
                .get()
                .header("User-Agent", "SUBCOLAB-Android/2.0 (https://github.com/22-db-22/SUBCOLAB)")
                .build()
            httpClient.newCall(broadReq).execute().use { resp ->
                if (!resp.isSuccessful) null else extractLrclibSearchResult(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private fun queryLyricsOvh(artist: String, title: String): String? {
        return runCatching {
            val aEnc = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
            val tEnc = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
            val req = Request.Builder()
                .url("https://api.lyrics.ovh/v1/$aEnc/$tEnc")
                .get()
                .header("User-Agent", "SUBCOLAB-Android/2.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseLyricsOvhJson(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private fun queryChartLyrics(artist: String, title: String): String? {
        return runCatching {
            val url = "http://api.chartlyrics.com/apiv1.asmx/SearchLyricDirect" +
                "?artist=${URLEncoder.encode(artist, "UTF-8")}" +
                "&song=${URLEncoder.encode(title, "UTF-8")}"
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "SUBCOLAB-Android/2.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseChartLyricsXml(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    // ---- Pure helpers (unit-tested directly without Android framework) ----

    private val BRACKET_NOISE_REGEX = Regex(
        "\\s*[\\[(]\\s*(?:official\\s*(?:music\\s*)?(?:video|audio|mv|m/v|lyric(?:s)?\\s*video|visualizer)|lyrics?|hd|hq|4k|8k|mv|m/v|feat\\.?[^)\\]]*|ft\\.?[^)\\]]*)\\s*[\\])]",
        RegexOption.IGNORE_CASE,
    )
    private val TRACK_PREFIX_REGEX = Regex("^\\d{1,3}\\s*[.\\-_)]\\s*")
    private val TIMESTAMP_LINE_REGEX = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\]")
    private val LRC_TAG_CAPTURE_REGEX = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val LRC_META_TAG_REGEX = Regex("^\\[(?:ar|ti|al|by|au|re|ve|length|offset):.*\\]$", RegexOption.IGNORE_CASE)

    fun parseLrcTimestampsToLyricsLines(lrcContent: String): List<LyricsLine> {
        val cleaned = lrcContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        if (cleaned.isBlank()) return emptyList()

        val rawEntries = ArrayList<Pair<Long, String>>()
        for (rawLine in cleaned.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || LRC_META_TAG_REGEX.matches(trimmed)) continue
            val matches = LRC_TAG_CAPTURE_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) continue
            val text = trimmed.replace(LRC_TAG_CAPTURE_REGEX, "").trim()
            if (text.isBlank()) continue
            for (m in matches) {
                val mins = m.groupValues[1].toLongOrNull() ?: continue
                val secs = m.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = m.groupValues.getOrNull(3).orEmpty()
                val fracMs = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val startMs = (mins * 60_000L) + (secs * 1_000L) + fracMs
                rawEntries.add(startMs to text)
            }
        }
        if (rawEntries.isEmpty()) return emptyList()

        val sorted = rawEntries.sortedBy { it.first }
        return sorted.mapIndexed { idx, (startMs, text) ->
            val nextStart = sorted.getOrNull(idx + 1)?.first
            val endMs = if (nextStart != null) {
                maxOf(startMs + 200L, nextStart - 50L)
            } else {
                startMs + 5_000L
            }
            LyricsLine(startMs = startMs, endMs = endMs, text = text)
        }
    }

    fun parsePlainOrTimedLines(raw: String): List<LyricsLine> {
        val timed = parseLrcTimestampsToLyricsLines(raw)
        return timed.ifEmpty { SubtitleManager.parsePlainTextToLyricsLines(raw) }
    }

    fun cleanQueryTitle(raw: String): String {
        return raw
            .replace('_', ' ')
            .replace(BRACKET_NOISE_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun parseArtistTitleFromFilename(rawName: String): Pair<String, String> {
        var stem = rawName.trim()
        val lastDot = stem.lastIndexOf('.')
        if (lastDot > 0 && stem.length - lastDot <= 6) {
            stem = stem.substring(0, lastDot)
        }
        stem = stem.replace(TRACK_PREFIX_REGEX, "").trim()
        val dashSeparators = listOf(" - ", " — ", " – ")
        for (sep in dashSeparators) {
            val idx = stem.indexOf(sep)
            if (idx > 0 && idx + sep.length < stem.length) {
                val left = cleanQueryTitle(stem.substring(0, idx))
                val right = cleanQueryTitle(stem.substring(idx + sep.length))
                if (left.isNotBlank() && right.isNotBlank()) {
                    return left to right
                }
            }
        }
        return "" to cleanQueryTitle(stem)
    }

    fun stripTimestampsToPlainText(raw: String): String {
        val cleaned = raw
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val outLines = cleaned.lines().map { line ->
            line.replace(TIMESTAMP_LINE_REGEX, "").trim()
        }
        // Collapse excessive blank lines while keeping verse spacing tidy
        val collapsed = ArrayList<String>()
        var lastBlank = true
        for (line in outLines) {
            if (line.isBlank()) {
                if (!lastBlank) {
                    collapsed.add("")
                    lastBlank = true
                }
            } else {
                collapsed.add(line)
                lastBlank = false
            }
        }
        return collapsed.joinToString("\n").trim()
    }

    fun parseFfmetadataLyrics(ffmetaText: String): String? {
        if (ffmetaText.isBlank()) return null
        val normalized = ffmetaText.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.lines()
        val currentValue = StringBuilder()
        var capturingLyrics = false
        val foundCandidates = ArrayList<String>()

        fun flush() {
            if (capturingLyrics) {
                val txt = currentValue.toString().trim()
                if (txt.isNotBlank()) foundCandidates.add(txt)
            }
            currentValue.setLength(0)
            capturingLyrics = false
        }

        for (rawLine in lines) {
            if (capturingLyrics && rawLine.endsWith("\\")) {
                currentValue.append(unescapeFfmetadataLine(rawLine.dropLast(1))).append('\n')
                continue
            } else if (capturingLyrics && !rawLine.contains('=') && !rawLine.startsWith("[")) {
                // Continuation of escaped multiline block or raw multiline continuation
                currentValue.append(unescapeFfmetadataLine(rawLine)).append('\n')
                continue
            }
            flush()
            if (rawLine.startsWith(";") || rawLine.startsWith("#") || rawLine.startsWith("[")) continue
            val eqIdx = rawLine.indexOf('=')
            if (eqIdx <= 0) continue
            val key = rawLine.substring(0, eqIdx).trim().lowercase()
            if (key == "lyrics" || key == "unsyncedlyrics" || key.startsWith("lyrics-")) {
                capturingLyrics = true
                val rhs = rawLine.substring(eqIdx + 1)
                if (rhs.endsWith("\\")) {
                    currentValue.append(unescapeFfmetadataLine(rhs.dropLast(1))).append('\n')
                } else {
                    currentValue.append(unescapeFfmetadataLine(rhs)).append('\n')
                }
            }
        }
        flush()
        val best = foundCandidates.firstOrNull { it.length >= 16 } ?: foundCandidates.firstOrNull()
        return best?.let { stripTimestampsToPlainText(it) }?.takeIf { it.isNotBlank() }
    }

    private fun unescapeFfmetadataLine(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                when (next) {
                    'n' -> sb.append('\n')
                    'r' -> Unit
                    '\\', '=', ';', '#' -> sb.append(next)
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    fun extractLrclibGetResult(rawJson: String): Pair<String?, String?>? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val plainRaw = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val plain = plainRaw?.let { stripTimestampsToPlainText(it) }
                ?: synced?.let { stripTimestampsToPlainText(it) }
            if (synced.isNullOrBlank() && plain.isNullOrBlank()) null else (synced to plain)
        }.getOrNull()
    }

    fun extractLrclibSearchResult(rawJson: String): Pair<String?, String?>? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val arr = json.parseToJsonElement(rawJson).jsonArray
            // Prefer an entry with valid syncedLyrics first
            for (el in arr) {
                val obj = el.jsonObject
                val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                if (!synced.isNullOrBlank()) {
                    val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                        ?.let { stripTimestampsToPlainText(it) }
                        ?: stripTimestampsToPlainText(synced)
                    return@runCatching synced to plain
                }
            }
            for (el in arr) {
                val obj = el.jsonObject
                val plainRaw = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                if (!plainRaw.isNullOrBlank()) {
                    return@runCatching null to stripTimestampsToPlainText(plainRaw)
                }
            }
            null
        }.getOrNull()
    }

    fun parseLrclibGetJson(rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.trim()
            if (!plain.isNullOrBlank()) return@runCatching stripTimestampsToPlainText(plain)
            val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.trim()
            if (!synced.isNullOrBlank()) return@runCatching stripTimestampsToPlainText(synced)
            null
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun parseLrclibSearchJson(rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val arr = json.parseToJsonElement(rawJson).jsonArray
            for (el in arr) {
                val obj = el.jsonObject
                val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.trim()
                if (!plain.isNullOrBlank()) return@runCatching stripTimestampsToPlainText(plain)
            }
            for (el in arr) {
                val obj = el.jsonObject
                val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.trim()
                if (!synced.isNullOrBlank()) return@runCatching stripTimestampsToPlainText(synced)
            }
            null
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun parseLyricsOvhJson(rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            val lyrics = obj["lyrics"]?.jsonPrimitive?.contentOrNull?.trim()
            lyrics?.let { stripTimestampsToPlainText(it) }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun parseChartLyricsXml(rawXml: String): String? {
        if (rawXml.isBlank()) return null
        // Try XmlPullParser first (on Android), fallback to safe regex if XmlPullParser unavailable in plain JVM
        val parsed = runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(rawXml))
            var eventType = parser.eventType
            var insideLyric = false
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        if (parser.name.equals("Lyric", ignoreCase = true)) insideLyric = true
                    }
                    XmlPullParser.TEXT -> {
                        if (insideLyric) {
                            val txt = parser.text?.trim().orEmpty()
                            if (txt.isNotBlank() && !txt.equals("Not found", ignoreCase = true)) {
                                return@runCatching stripTimestampsToPlainText(txt)
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("Lyric", ignoreCase = true)) insideLyric = false
                    }
                }
                eventType = parser.next()
            }
            null
        }.getOrNull()
        if (!parsed.isNullOrBlank()) return parsed

        val match = Regex("<Lyric>([\\s\\S]*?)</Lyric>", RegexOption.IGNORE_CASE).find(rawXml)
            ?: return null
        val inner = match.groupValues[1]
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .trim()
        if (inner.isBlank() || inner.equals("Not found", ignoreCase = true)) return null
        return stripTimestampsToPlainText(inner).takeIf { it.isNotBlank() }
    }
}
