package com.subcolab.android.gemini

import android.content.Context
import android.util.Base64
import com.subcolab.android.media.StreamExtractor
import com.subcolab.android.model.GeminiModelInfo
import com.subcolab.android.model.GeminiModelTier
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.StructuredMusicCue
import com.subcolab.android.model.StructuredVideoCue
import com.subcolab.android.model.SubtitleCue
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class GeminiCascadeExhaustedException(
    message: String,
    val had404Model: Boolean = false,
) : IllegalStateException(message)

/**
 * Compact audio encoder & structured JSON Gemini generateContent client for video subtitles and music lyrics.
 */
class GeminiClient(
    private val context: Context,
    private val registry: GeminiModelRegistry,
) {
    companion object {
        private const val TAG = "GeminiClient"
        private const val BASE_GENERATE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        const val MAX_INLINE_AUDIO_BYTES = 15_500_000L

        private val BLOCKED_FINISH_REASONS = setOf(
            "SAFETY",
            "RECITATION",
            "PROHIBITED_CONTENT",
            "BLOCKLIST",
            "SPII",
            "IMAGE_SAFETY",
            "OTHER",
        )

        fun timeoutsFor(tier: GeminiModelTier, qualityMode: SubtitleQualityMode): Pair<Long, Long> {
            return when (qualityMode) {
                SubtitleQualityMode.FAST -> when (tier) {
                    GeminiModelTier.FLASH_LITE -> 5_000L to 18_000L
                    GeminiModelTier.FLASH -> 5_000L to 18_000L
                    GeminiModelTier.NORMAL -> 4_000L to 10_000L
                }
                SubtitleQualityMode.QUALITY -> when (tier) {
                    GeminiModelTier.NORMAL -> 5_000L to 15_000L
                    GeminiModelTier.FLASH -> 6_000L to 22_000L
                    GeminiModelTier.FLASH_LITE -> 6_000L to 22_000L
                }
            }
        }

        fun extractResponseText(rawResponseJson: String, json: Json = Json { ignoreUnknownKeys = true }): Pair<String, String?> {
            val root = json.parseToJsonElement(rawResponseJson).jsonObject
            val promptFeedbackBlock = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull
            if (!promptFeedbackBlock.isNullOrBlank()) {
                return "" to promptFeedbackBlock
            }
            val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return "" to "EMPTY_CANDIDATES"
            val finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
            if (finishReason != null && finishReason.uppercase(Locale.US) in BLOCKED_FINISH_REASONS) {
                return "" to finishReason.uppercase(Locale.US)
            }
            val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
            val text = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("\n")
                .trim()
            return text to finishReason
        }

        fun stripJsonFence(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val firstNewline = trimmed.indexOf('\n')
            val withoutOpen = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
            return withoutOpen.removeSuffix("```").trim()
        }

        fun parseAndValidateVideoCues(
            rawModelText: String,
            offsetMs: Long = 0L,
            json: Json = Json { ignoreUnknownKeys = true },
        ): List<StructuredVideoCue> {
            val cleaned = stripJsonFence(rawModelText)
            if (cleaned.isBlank()) return emptyList()
            val root = json.parseToJsonElement(cleaned).jsonObject
            val arr = root["cues"]?.jsonArray ?: return emptyList()
            val rawValid = ArrayList<StructuredVideoCue>(arr.size)
            for (elem in arr) {
                val obj = elem.jsonObject
                val s = obj["start_ms"]?.jsonPrimitive?.longOrNull ?: continue
                val e = obj["end_ms"]?.jsonPrimitive?.longOrNull ?: continue
                val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (s < 0L || e <= s || text.isBlank()) continue
                rawValid.add(
                    StructuredVideoCue(
                        startMs = (s + offsetMs).coerceAtLeast(0L),
                        endMs = (e + offsetMs).coerceAtLeast(s + offsetMs + 250L),
                        text = text,
                    ),
                )
            }
            if (rawValid.isEmpty()) return emptyList()
            // Reject wildly malformed batches where most items failed validation
            if (arr.size >= 4 && rawValid.size * 2 < arr.size) return emptyList()
            return rawValid.sortedBy { it.startMs }
        }

        fun parseAndValidateMusicCues(
            rawModelText: String,
            json: Json = Json { ignoreUnknownKeys = true },
        ): List<StructuredMusicCue> {
            val cleaned = stripJsonFence(rawModelText)
            if (cleaned.isBlank()) return emptyList()
            val root = json.parseToJsonElement(cleaned).jsonObject
            val arr = root["cues"]?.jsonArray ?: return emptyList()
            val valid = ArrayList<StructuredMusicCue>(arr.size)
            for (elem in arr) {
                val obj = elem.jsonObject
                val s = obj["start_ms"]?.jsonPrimitive?.longOrNull ?: continue
                val e = obj["end_ms"]?.jsonPrimitive?.longOrNull ?: continue
                val orig = obj["original"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val en = obj["english"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val tr = obj["transliteration"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (s < 0L || e <= s || (orig.isBlank() && en.isBlank())) continue
                valid.add(
                    StructuredMusicCue(
                        startMs = s,
                        endMs = e.coerceAtLeast(s + 300L),
                        original = orig.ifBlank { en },
                        english = en.ifBlank { orig },
                        transliteration = tr,
                    ),
                )
            }
            if (valid.isEmpty()) return emptyList()
            if (arr.size >= 4 && valid.size * 2 < arr.size) return emptyList()
            return valid.sortedBy { it.startMs }
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val baseOkHttp = OkHttpClient.Builder().build()

    private suspend fun OkHttpClient.executeCancellable(request: Request): Response {
        return suspendCancellableCoroutine { cont ->
            val call = newCall(request)
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        runCatching { response.close() }
                    }
                }
            })
        }
    }

    /**
     * Compresses full audio or slices a chunk [startSec, startSec + durationSec] to 16 kHz mono MP3 (or AAC)
     * kept cleanly under [MAX_INLINE_AUDIO_BYTES] so base64 upload stays fast and within API limits.
     * Optionally applies a local vocal-focus filter on-device without starting Colab.
     */
    suspend fun prepareCompactAudioForGemini(
        inputMediaFile: File,
        outDir: File,
        tag: String,
        startSec: Double = 0.0,
        durationSec: Double = 0.0,
        vocalBoost: Boolean = false,
        cleanAudio: Boolean = false,
    ): Pair<File, String> = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        outDir.mkdirs()
        val timeArgs = buildList {
            if (startSec > 0.1) {
                add("-ss")
                add(String.format(Locale.US, "%.2f", startSec))
            }
            if (durationSec > 0.5) {
                add("-t")
                add(String.format(Locale.US, "%.2f", durationSec))
            }
        }
        val filterAttempts: List<List<String>> = when {
            vocalBoost && cleanAudio -> listOf(
                listOf("-af", "highpass=f=120,lowpass=f=7500,afftdn=nf=-25,dynaudnorm=f=150:g=15"),
                emptyList(),
            )
            vocalBoost -> listOf(
                listOf("-af", "highpass=f=120,lowpass=f=7500,afftdn=nf=-22,dynaudnorm=f=150:g=15"),
                emptyList(),
            )
            cleanAudio -> listOf(
                listOf("-af", "highpass=f=60,afftdn=nf=-25,loudnorm=I=-16:TP=-1.5:LRA=11"),
                emptyList(),
            )
            else -> listOf(emptyList())
        }

        // Prefer compact 16 kHz mono MP3 (24 kbps -> ~180 KB/min), fallback to AAC .m4a
        val mp3Out = File(outDir, "${tag}.mp3")
        for (afArgs in filterAttempts) {
            currentCoroutineContext().ensureActive()
            if (mp3Out.exists()) mp3Out.delete()
            val mp3Ok = try {
                val cmd = buildList {
                    addAll(listOf("-nostdin", "-y", "-err_detect", "ignore_err"))
                    addAll(timeArgs)
                    addAll(
                        listOf(
                            "-i", inputMediaFile.absolutePath,
                            "-vn", "-sn", "-dn",
                        ),
                    )
                    addAll(afArgs)
                    addAll(
                        listOf(
                            "-ac", "1", "-ar", "16000",
                            "-c:a", "libmp3lame", "-b:a", "24k",
                            mp3Out.absolutePath,
                        ),
                    )
                }
                val code = StreamExtractor.runFfmpegCancellable(context, cmd)
                code == 0 && mp3Out.exists() && mp3Out.length() in 1L..MAX_INLINE_AUDIO_BYTES
            } catch (ce: CancellationException) {
                mp3Out.delete()
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (mp3Ok) return@withContext mp3Out to "audio/mp3"
            mp3Out.delete()
        }

        val aacOut = File(outDir, "${tag}.m4a")
        for (afArgs in filterAttempts) {
            currentCoroutineContext().ensureActive()
            if (aacOut.exists()) aacOut.delete()
            val aacOk = try {
                val cmd = buildList {
                    addAll(listOf("-nostdin", "-y", "-err_detect", "ignore_err"))
                    addAll(timeArgs)
                    addAll(
                        listOf(
                            "-i", inputMediaFile.absolutePath,
                            "-vn", "-sn", "-dn",
                        ),
                    )
                    addAll(afArgs)
                    addAll(
                        listOf(
                            "-ac", "1", "-ar", "16000",
                            "-c:a", "aac", "-b:a", "24k",
                            aacOut.absolutePath,
                        ),
                    )
                }
                val code = StreamExtractor.runFfmpegCancellable(context, cmd)
                code == 0 && aacOut.exists() && aacOut.length() in 1L..MAX_INLINE_AUDIO_BYTES
            } catch (ce: CancellationException) {
                aacOut.delete()
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (aacOk) return@withContext aacOut to "audio/mp4"
            aacOut.delete()
        }

        currentCoroutineContext().ensureActive()
        if (startSec <= 0.1 && durationSec <= 0.0 && inputMediaFile.exists() && inputMediaFile.length() in 1L..MAX_INLINE_AUDIO_BYTES) {
            val mime = when (inputMediaFile.extension.lowercase()) {
                "mp3" -> "audio/mp3"
                "opus" -> "audio/ogg"
                "ogg" -> "audio/ogg"
                "wav" -> "audio/wav"
                "flac" -> "audio/flac"
                else -> "audio/mp4"
            }
            return@withContext inputMediaFile to mime
        }
        error("Unable to encode compact audio chunk under ${MAX_INLINE_AUDIO_BYTES / 1024} KB for Gemini.")
    }

    suspend fun transcribeVideoChunkEnglishOnly(
        apiKey: String,
        audioFile: File,
        audioMimeType: String,
        sourceLang: String,
        qualityMode: SubtitleQualityMode,
        continuityContextCues: List<StructuredVideoCue>,
        offsetMs: Long,
        videoTitleHint: String? = null,
        vocalBoost: Boolean = false,
        onStatus: (String) -> Unit = {},
    ): Result<List<StructuredVideoCue>> {
        currentCoroutineContext().ensureActive()
        registry.ensureFreshIfWeeklyDue(apiKey)
        currentCoroutineContext().ensureActive()
        val audioB64 = withContext(Dispatchers.IO) {
            Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
        }
        val langNote = if (sourceLang.isBlank() || sourceLang.equals("auto", ignoreCase = true)) {
            "Detect the spoken language automatically."
        } else {
            "Expected spoken language code: '$sourceLang'."
        }
        val contextBlock = if (continuityContextCues.isNotEmpty()) {
            val tail = continuityContextCues.takeLast(2).joinToString("\n") { c ->
                "- [${c.startMs}ms..${c.endMs}ms] ${c.text}"
            }
            "\nRead-only continuity context from immediately before this audio slice (DO NOT include these earlier lines in your output):\n$tail\n"
        } else ""
        val titleNote = videoTitleHint?.takeIf { it.isNotBlank() }?.let { "\nTitle context: $it\n" }.orEmpty()
        val vocalNote = if (vocalBoost) {
            "\n- Background music or sound effects may be loud; prioritize isolating foreground spoken dialogue/vocals."
        } else ""

        val prompt = """
            Listen to the attached audio track and produce accurate, natural English translated subtitles ONLY.
            $langNote$titleNote$contextBlock
            Rules:
            - Output ONLY English translated text in each cue's "text" field (no original script, no romanization/transliteration).
            - Use millisecond timestamps relative to THIS audio clip (0 = start of this audio clip).
            - Ensure start_ms >= 0, end_ms > start_ms, concise 1-2 line readable subtitle cues aligned closely with speech.$vocalNote
            - If no speech occurs, return {"cues":[]}.
        """.trimIndent()

        val schema = buildVideoResponseSchema()
        return executeCascade(
            apiKey = apiKey,
            qualityMode = qualityMode,
            promptText = prompt,
            audioBase64 = audioB64,
            audioMimeType = audioMimeType,
            responseSchema = schema,
            onStatus = onStatus,
        ) { modelText ->
            val cues = parseAndValidateVideoCues(modelText, offsetMs = offsetMs, json = json)
            if (cues.isEmpty()) throw IllegalStateException("Gemini returned 0 valid English subtitle cues")
            cues
        }
    }

    suspend fun transcribeMusicThreeLineLyrics(
        apiKey: String,
        audioFile: File,
        audioMimeType: String,
        trackTitle: String,
        artistHint: String?,
        qualityMode: SubtitleQualityMode,
        onStatus: (String) -> Unit = {},
    ): Result<List<StructuredMusicCue>> {
        registry.ensureFreshIfWeeklyDue(apiKey)
        val audioB64 = withContext(Dispatchers.IO) {
            Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
        }
        val artistLine = artistHint?.takeIf { it.isNotBlank() }?.let { " by $it" }.orEmpty()
        val prompt = """
            Listen carefully to the song "$trackTitle"$artistLine and output synchronized 3-line lyrics in JSON.
            For EVERY sung line, populate:
            - "start_ms": integer start timestamp in milliseconds (>= 0)
            - "end_ms": integer end timestamp in milliseconds (> start_ms)
            - "original": exact lyric line in the original sung language/script (UTF-8, e.g. Hangul/Kanji/Devanagari/etc.)
            - "english": natural fluent English translation of that line
            - "transliteration": phonetic Latin romanization (leave empty string "" if the original line is already English)
            Preserve line timing cleanly aligned to the vocals.
        """.trimIndent()

        val schema = buildMusicResponseSchema()
        return executeCascade(
            apiKey = apiKey,
            qualityMode = qualityMode,
            promptText = prompt,
            audioBase64 = audioB64,
            audioMimeType = audioMimeType,
            responseSchema = schema,
            onStatus = onStatus,
        ) { modelText ->
            val cues = parseAndValidateMusicCues(modelText, json = json)
            if (cues.isEmpty()) throw IllegalStateException("Gemini returned 0 valid 3-line lyrics cues")
            cues
        }
    }

    /**
     * Lightweight text-only Gemini helper used when music lyrics fell back to Colab Whisper:
     * preserves Whisper's timed lines and ensures clean English + romanized transliteration.
     */
    suspend fun enrichWhisperMusicCuesTextOnly(
        apiKey: String,
        qualityMode: SubtitleQualityMode,
        origCues: List<SubtitleCue>,
        fallbackEnCues: List<SubtitleCue>,
        trackTitle: String,
    ): Result<List<StructuredMusicCue>> {
        if (origCues.isEmpty()) return Result.failure(IllegalArgumentException("No original cues to enrich"))
        val linesBlock = origCues.mapIndexed { idx, c ->
            val roughEn = fallbackEnCues.getOrNull(idx)?.text.orEmpty()
            "${c.startMs}|${c.endMs}|${c.text}|$roughEn"
        }.joinToString("\n")
        val prompt = """
            Format and refine synchronized 3-line song lyrics for "$trackTitle".
            Each input row is `start_ms|end_ms|original_line|whisper_english_hint`:
            $linesBlock

            Return JSON `cues` keeping EXACT `start_ms` and `end_ms` from input:
            - `original`: clean original lyric line in its native UTF-8 script
            - `english`: accurate, natural English translation
            - `transliteration`: phonetic Latin romanization (or "" if original is already English)
        """.trimIndent()

        return executeCascade(
            apiKey = apiKey,
            qualityMode = qualityMode,
            promptText = prompt,
            audioBase64 = null,
            audioMimeType = null,
            responseSchema = buildMusicResponseSchema(),
            onStatus = {},
        ) { modelText ->
            val cues = parseAndValidateMusicCues(modelText, json = json)
            if (cues.isEmpty()) throw IllegalStateException("Empty enriched music cues")
            cues
        }
    }

    /**
     * Translates + romanizes existing lyric lines (timed OR untimed) keyed strictly by line index,
     * never touching timestamps. Batches in 45-line groups for long songs.
     */
    suspend fun translateAndTransliterateLinesTextOnly(
        apiKey: String,
        qualityMode: SubtitleQualityMode,
        trackTitle: String,
        lines: List<String>,
        onStatus: (String) -> Unit = {},
    ): Result<Map<Int, Pair<String, String>>> {
        if (lines.isEmpty()) return Result.failure(IllegalArgumentException("No lyrics lines to translate"))
        val combined = LinkedHashMap<Int, Pair<String, String>>(lines.size)
        val batchSize = 45
        var start = 0
        while (start < lines.size) {
            currentCoroutineContext().ensureActive()
            val end = minOf(lines.size, start + batchSize)
            val linesBlock = (start until end).joinToString("\n") { idx ->
                "$idx|${lines[idx].replace("\n", " ").trim()}"
            }
            val prompt = """
                Translate and transliterate song lyrics for "$trackTitle".
                Each input row is `idx|original_line`:
                $linesBlock

                Return JSON `lines` containing ONE entry for EVERY `idx` in this batch:
                - `idx`: exact integer `idx` from the input
                - `english`: accurate, natural English translation (if already English, return clean English)
                - `transliteration`: phonetic Latin romanization of `original_line` (or "" if `original_line` already uses Latin script)
            """.trimIndent()

            val batchResult = executeCascade(
                apiKey = apiKey,
                qualityMode = qualityMode,
                promptText = prompt,
                audioBase64 = null,
                audioMimeType = null,
                responseSchema = buildLyricsLinesEnrichSchema(),
                onStatus = { status -> onStatus("Gemini AI (lines ${start + 1}–$end): $status") },
            ) { modelText ->
                val parsed = parseLyricsLineEnrichments(modelText, json = json)
                if (parsed.isEmpty()) throw IllegalStateException("Empty lyric enrichment output")
                parsed
            }
            currentCoroutineContext().ensureActive()
            if (batchResult.isFailure) {
                return Result.failure(batchResult.exceptionOrNull()!!)
            }
            combined.putAll(batchResult.getOrThrow())
            start = end
        }
        return Result.success(combined)
    }

    private fun parseLyricsLineEnrichments(rawText: String, json: Json): Map<Int, Pair<String, String>> {
        val cleaned = stripJsonFence(rawText)
        val root = json.parseToJsonElement(cleaned).jsonObject
        val arr = root["lines"]?.jsonArray ?: return emptyMap()
        val out = LinkedHashMap<Int, Pair<String, String>>(arr.size)
        for (el in arr) {
            val obj = el.jsonObject
            val idx = obj["idx"]?.jsonPrimitive?.intOrNull ?: continue
            val en = obj["english"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val tr = obj["transliteration"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            out[idx] = en to tr
        }
        return out
    }

    /**
     * Translates already-timed original-language SubtitleCues into English using Gemini text translation,
     * preserving exact timestamps for Hybrid Local ASR + Gemini Translate mode.
     */
    suspend fun translateSubtitleCuesTextOnly(
        apiKey: String,
        qualityMode: SubtitleQualityMode,
        cues: List<SubtitleCue>,
        sourceLangHint: String,
        onStatus: (String) -> Unit = {},
    ): Result<List<SubtitleCue>> {
        if (cues.isEmpty()) return Result.success(emptyList())
        val translatedTexts = LinkedHashMap<Int, String>(cues.size)
        val batchSize = 45
        var start = 0
        while (start < cues.size) {
            currentCoroutineContext().ensureActive()
            val end = minOf(cues.size, start + batchSize)
            val rows = (start until end).joinToString("\n") { idx ->
                "$idx|${cues[idx].text.replace("\n", " ").trim()}"
            }
            val langLabel = sourceLangHint.ifBlank { "auto-detected language" }
            val prompt = """
                Translate these video subtitle lines from $langLabel into natural, fluent English.
                Keep each line concise and readable as a subtitle. Preserve slang, tone, and speaker intent.
                Input rows (`idx|text`):
                $rows

                Return JSON `lines` with ONE entry for EVERY `idx`:
                - `idx`: exact integer index from input
                - `english`: English translation
            """.trimIndent()

            val schema = buildJsonObject {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("lines") {
                        put("type", "ARRAY")
                        putJsonObject("items") {
                            put("type", "OBJECT")
                            putJsonObject("properties") {
                                putJsonObject("idx") { put("type", "INTEGER") }
                                putJsonObject("english") { put("type", "STRING") }
                            }
                            put("required", JsonArray(listOf(JsonPrimitive("idx"), JsonPrimitive("english"))))
                        }
                    }
                }
                put("required", JsonArray(listOf(JsonPrimitive("lines"))))
            }

            val batchResult = executeCascade(
                apiKey = apiKey,
                qualityMode = qualityMode,
                promptText = prompt,
                audioBase64 = null,
                audioMimeType = null,
                responseSchema = schema,
                onStatus = { st -> onStatus("Gemini Translate (${start + 1}–$end): $st") },
            ) { modelText ->
                val cleaned = stripJsonFence(modelText)
                val root = json.parseToJsonElement(cleaned).jsonObject
                val arr = root["lines"]?.jsonArray ?: throw IllegalStateException("Missing lines array")
                val out = LinkedHashMap<Int, String>(arr.size)
                for (el in arr) {
                    val obj = el.jsonObject
                    val idx = obj["idx"]?.jsonPrimitive?.intOrNull ?: continue
                    val en = obj["english"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    out[idx] = en
                }
                out
            }
            if (batchResult.isFailure) {
                return Result.failure(batchResult.exceptionOrNull()!!)
            }
            translatedTexts.putAll(batchResult.getOrThrow())
            start = end
        }
        val mapped = cues.mapIndexed { idx, cue ->
            val enText = translatedTexts[idx]?.takeIf { it.isNotBlank() } ?: cue.text
            cue.copy(index = idx + 1, text = enText)
        }
        return Result.success(mapped)
    }

    /**
     * Reusable single-request compact JSON text helper (temperature = 0.0 by default)
     * sharing the exact same GeminiModelRegistry model rotation, cooldowns, and HTTP 429 handling.
     */
    suspend fun runCompactJsonPrompt(
        apiKey: String,
        qualityMode: SubtitleQualityMode = SubtitleQualityMode.FAST,
        promptText: String,
        responseSchema: JsonObject? = null,
        temperature: Double = 0.0,
        onStatus: (String) -> Unit = {},
    ): Result<String> {
        currentCoroutineContext().ensureActive()
        registry.ensureFreshIfWeeklyDue(apiKey)
        currentCoroutineContext().ensureActive()
        return executeCascade(
            apiKey = apiKey,
            qualityMode = qualityMode,
            promptText = promptText,
            audioBase64 = null,
            audioMimeType = null,
            responseSchema = responseSchema,
            temperature = temperature,
            onStatus = onStatus,
        ) { modelText ->
            val cleaned = stripJsonFence(modelText)
            if (cleaned.isBlank()) throw IllegalStateException("Empty JSON response from Gemini")
            cleaned
        }
    }

    private suspend fun <T> executeCascade(
        apiKey: String,
        qualityMode: SubtitleQualityMode,
        promptText: String,
        audioBase64: String?,
        audioMimeType: String?,
        responseSchema: JsonObject?,
        onStatus: (String) -> Unit,
        temperature: Double = 0.2,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val candidates = registry.getOrderedCandidates(qualityMode)
        if (candidates.isEmpty()) {
            return@withContext Result.failure(GeminiCascadeExhaustedException("All Gemini models are on cooldown."))
        }
        var lastErr: Throwable? = null
        var saw404 = false

        for (model in candidates) {
            currentCoroutineContext().ensureActive()
            onStatus("Gemini AI (${model.id})...")
            val attempt = callSingleModelWithThinkingRetry(
                apiKey = apiKey,
                model = model,
                qualityMode = qualityMode,
                promptText = promptText,
                audioBase64 = audioBase64,
                audioMimeType = audioMimeType,
                responseSchema = responseSchema,
                temperature = temperature,
            )
            currentCoroutineContext().ensureActive()
            if (attempt.isSuccess) {
                val rawText = attempt.getOrThrow()
                val parsed = try {
                    Result.success(parser(rawText))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (parsed.isSuccess) {
                    return@withContext parsed
                }
                lastErr = parsed.exceptionOrNull()
                AppLogger.w(TAG, "Gemini model ${model.id} returned invalid/empty structured output: ${lastErr?.message}")
                continue
            }

            val err = attempt.exceptionOrNull()
            if (err is CancellationException) throw err
            lastErr = err
            if (err is GeminiHttpException) {
                if (err.code == 404) {
                    saw404 = true
                }
                registry.recordModelFailure(model.id, err.code, err.body, err.retryAfterHeader)
            }
            AppLogger.w(TAG, "Gemini model ${model.id} failed (${err?.message}); cascading to next tier...")
        }

        currentCoroutineContext().ensureActive()
        if (saw404) {
            try {
                registry.refreshCatalog(apiKey, force = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
        Result.failure(
            GeminiCascadeExhaustedException(
                message = lastErr?.message ?: "All Gemini models failed",
                had404Model = saw404,
            ),
        )
    }

    private suspend fun callSingleModelWithThinkingRetry(
        apiKey: String,
        model: GeminiModelInfo,
        qualityMode: SubtitleQualityMode,
        promptText: String,
        audioBase64: String?,
        audioMimeType: String?,
        responseSchema: JsonObject?,
        temperature: Double = 0.2,
    ): Result<String> {
        currentCoroutineContext().ensureActive()
        val useThinking = model.majorVersion >= 4
        val first = performGenerateContentHttp(
            apiKey = apiKey,
            model = model,
            qualityMode = qualityMode,
            includeThinking = useThinking,
            promptText = promptText,
            audioBase64 = audioBase64,
            audioMimeType = audioMimeType,
            responseSchema = responseSchema,
            temperature = temperature,
        )
        if (first.isFailure && useThinking) {
            val err = first.exceptionOrNull()
            if (err is CancellationException) throw err
            if (err is GeminiHttpException && err.code == 400 && (
                    err.body.contains("thinkingConfig", ignoreCase = true) ||
                        err.body.contains("thinkingLevel", ignoreCase = true) ||
                        err.body.contains("Unknown name", ignoreCase = true)
                    )
            ) {
                currentCoroutineContext().ensureActive()
                AppLogger.w(TAG, "Retrying ${model.id} once without thinkingConfig after HTTP 400")
                return performGenerateContentHttp(
                    apiKey = apiKey,
                    model = model,
                    qualityMode = qualityMode,
                    includeThinking = false,
                    promptText = promptText,
                    audioBase64 = audioBase64,
                    audioMimeType = audioMimeType,
                    responseSchema = responseSchema,
                    temperature = temperature,
                )
            }
        }
        return first
    }

    private suspend fun performGenerateContentHttp(
        apiKey: String,
        model: GeminiModelInfo,
        qualityMode: SubtitleQualityMode,
        includeThinking: Boolean,
        promptText: String,
        audioBase64: String?,
        audioMimeType: String?,
        responseSchema: JsonObject?,
        temperature: Double = 0.2,
    ): Result<String> {
        return try {
            currentCoroutineContext().ensureActive()
            val (connectMs, callMs) = timeoutsFor(model.tier, qualityMode)
            val client = baseOkHttp.newBuilder()
                .connectTimeout(connectMs, TimeUnit.MILLISECONDS)
                .callTimeout(callMs, TimeUnit.MILLISECONDS)
                .readTimeout(callMs, TimeUnit.MILLISECONDS)
                .writeTimeout(callMs, TimeUnit.MILLISECONDS)
                .build()

            val payloadObj = buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", promptText) })
                            if (!audioBase64.isNullOrBlank() && !audioMimeType.isNullOrBlank()) {
                                add(buildJsonObject {
                                    putJsonObject("inlineData") {
                                        put("mimeType", audioMimeType)
                                        put("data", audioBase64)
                                    }
                                })
                            }
                        })
                    })
                })
                putJsonObject("generationConfig") {
                    put("temperature", temperature)
                    put("responseMimeType", "application/json")
                    if (responseSchema != null) {
                        put("responseSchema", responseSchema)
                    }
                    if (includeThinking) {
                        putJsonObject("thinkingConfig") {
                            put(
                                "thinkingLevel",
                                if (qualityMode == SubtitleQualityMode.FAST) "low" else "medium",
                            )
                        }
                    }
                }
            }

            val req = Request.Builder()
                .url("$BASE_GENERATE_URL/${model.id}:generateContent")
                .post(payloadObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("x-goog-api-key", apiKey.trim())
                .header("Accept", "application/json")
                .build()

            client.executeCancellable(req).use { resp ->
                currentCoroutineContext().ensureActive()
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw GeminiHttpException(resp.code, rawBody, resp.header("retry-after"))
                }
                val (text, finishOrBlock) = extractResponseText(rawBody, json)
                if (finishOrBlock != null && finishOrBlock.uppercase(Locale.US) in BLOCKED_FINISH_REASONS) {
                    throw IllegalStateException("Gemini blocked response ($finishOrBlock)")
                }
                if (text.isBlank()) {
                    throw IllegalStateException("Gemini returned empty text (${finishOrBlock ?: "blank"})")
                }
                Result.success(text)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun buildVideoResponseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            putJsonObject("cues") {
                put("type", "ARRAY")
                putJsonObject("items") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("start_ms") { put("type", "INTEGER") }
                        putJsonObject("end_ms") { put("type", "INTEGER") }
                        putJsonObject("text") { put("type", "STRING") }
                    }
                    put("required", JsonArray(listOf(JsonPrimitive("start_ms"), JsonPrimitive("end_ms"), JsonPrimitive("text"))))
                }
            }
        }
        put("required", JsonArray(listOf(JsonPrimitive("cues"))))
    }

    private fun buildMusicResponseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            putJsonObject("cues") {
                put("type", "ARRAY")
                putJsonObject("items") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("start_ms") { put("type", "INTEGER") }
                        putJsonObject("end_ms") { put("type", "INTEGER") }
                        putJsonObject("original") { put("type", "STRING") }
                        putJsonObject("english") { put("type", "STRING") }
                        putJsonObject("transliteration") { put("type", "STRING") }
                    }
                    put(
                        "required",
                        JsonArray(
                            listOf(
                                JsonPrimitive("start_ms"),
                                JsonPrimitive("end_ms"),
                                JsonPrimitive("original"),
                                JsonPrimitive("english"),
                                JsonPrimitive("transliteration"),
                            ),
                        ),
                    )
                }
            }
        }
        put("required", JsonArray(listOf(JsonPrimitive("cues"))))
    }

    private fun buildLyricsLinesEnrichSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            putJsonObject("lines") {
                put("type", "ARRAY")
                putJsonObject("items") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("idx") { put("type", "INTEGER") }
                        putJsonObject("english") { put("type", "STRING") }
                        putJsonObject("transliteration") { put("type", "STRING") }
                    }
                    put(
                        "required",
                        JsonArray(
                            listOf(
                                JsonPrimitive("idx"),
                                JsonPrimitive("english"),
                                JsonPrimitive("transliteration"),
                            ),
                        ),
                    )
                }
            }
        }
        put("required", JsonArray(listOf(JsonPrimitive("lines"))))
    }

    private class GeminiHttpException(
        val code: Int,
        val body: String,
        val retryAfterHeader: String?,
    ) : IllegalStateException("Gemini HTTP $code: ${body.take(240)}")
}
