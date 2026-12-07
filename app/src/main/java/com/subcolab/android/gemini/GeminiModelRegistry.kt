package com.subcolab.android.gemini

import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.model.GeminiCooldownReason
import com.subcolab.android.model.GeminiModelCooldown
import com.subcolab.android.model.GeminiModelInfo
import com.subcolab.android.model.GeminiModelTier
import com.subcolab.android.model.GeminiRegistryCache
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Weekly auto-updating Gemini model registry via Google AI Studio v1beta/models endpoint.
 * Filters non-multimodal-content models, classifies FLASH_LITE / FLASH / NORMAL,
 * sorts by semantic version descending -> GA before preview/exp -> outputTokenLimit descending,
 * and manages smart per-model rate-limit / billing cooldowns.
 */
class GeminiModelRegistry(
    private val stateStore: AppPrivateStateStore,
) {
    companion object {
        private const val TAG = "GeminiModelRegistry"
        private const val MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        const val WEEKLY_SYNC_INTERVAL_MS = 7L * 24L * 3600L * 1000L
        const val PAID_COOLDOWN_MS = 24L * 3600L * 1000L
        const val DEFAULT_RATE_LIMIT_COOLDOWN_MS = 60_000L
        const val DAILY_RATE_LIMIT_COOLDOWN_MS = 6L * 3600L * 1000L

        private val EXCLUDED_SUBSTRINGS = listOf(
            "embedding",
            "aqa",
            "imagen",
            "veo",
            "lyria",
            "tts",
            "transcribe",
            "live",
            "omni",
            "nano-banana",
            "image",
            "robotics",
            "genie",
            "decision",
            "gemma",
            "deep-research",
            "computer-use",
            "learnlm",
        )

        private val VERSION_REGEX = Regex("""gemini-(\d+)(?:\.(\d+))?""", RegexOption.IGNORE_CASE)
        private val RETRY_SEC_REGEX = Regex("""(\d+(?:\.\d+)?)\s*s\b""", RegexOption.IGNORE_CASE)

        val COLD_START_SEEDS: List<GeminiModelInfo> = listOf(
            parseModelInfo("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", 65536),
            parseModelInfo("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", 65536),
            parseModelInfo("gemini-3.8-flash", "Gemini 3.8 Flash", 65536),
            parseModelInfo("gemini-3.6-flash", "Gemini 3.6 Flash", 65536),
            parseModelInfo("gemini-4-hydrogen", "Gemini 4 Hydrogen", 65536),
        )

        fun isExcludedModelId(idLower: String): Boolean {
            return EXCLUDED_SUBSTRINGS.any { bad -> idLower.contains(bad) }
        }

        fun classifyTier(modelId: String): GeminiModelTier {
            val lower = modelId.lowercase()
            return when {
                lower.contains("flash-lite") -> GeminiModelTier.FLASH_LITE
                lower.contains("flash") -> GeminiModelTier.FLASH
                else -> GeminiModelTier.NORMAL
            }
        }

        fun parseModelInfo(
            rawId: String,
            displayName: String = "",
            outputTokenLimit: Int = 8192,
        ): GeminiModelInfo {
            val cleanId = rawId.removePrefix("models/").trim()
            val lower = cleanId.lowercase()
            val match = VERSION_REGEX.find(lower)
            val major = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val minor = match?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
            val isPreview = lower.contains("-preview") ||
                lower.contains("-exp") ||
                lower.endsWith("-latest")
            return GeminiModelInfo(
                id = cleanId,
                displayName = displayName.ifBlank { cleanId },
                tier = classifyTier(cleanId),
                outputTokenLimit = outputTokenLimit.coerceAtLeast(1024),
                isPreviewOrExp = isPreview,
                majorVersion = major,
                minorVersion = minor,
            )
        }

        fun parseModelsJsonCatalog(
            rawJson: String,
            jsonParser: Json = Json { ignoreUnknownKeys = true },
        ): Pair<List<GeminiModelInfo>, String?> {
            val root = jsonParser.parseToJsonElement(rawJson).jsonObject
            val nextPage = root["nextPageToken"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val arr = root["models"]?.jsonArray ?: return emptyList<GeminiModelInfo>() to nextPage
            val parsed = ArrayList<GeminiModelInfo>(arr.size)
            for (elem in arr) {
                val obj = elem.jsonObject
                val fullName = obj["name"]?.jsonPrimitive?.content.orEmpty().trim()
                val cleanId = fullName.removePrefix("models/").trim()
                val idLower = cleanId.lowercase()
                if (cleanId.isBlank() || !idLower.startsWith("gemini")) continue
                if (isExcludedModelId(idLower)) continue

                val methods = obj["supportedGenerationMethods"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.content.trim() }
                    .orEmpty()
                if (methods.none { it == "generateContent" }) continue

                val display = obj["displayName"]?.jsonPrimitive?.content.orEmpty().trim()
                val outLimit = obj["outputTokenLimit"]?.jsonPrimitive?.intOrNull ?: 8192
                parsed.add(parseModelInfo(cleanId, display, outLimit))
            }
            return sortModelsCatalog(parsed) to nextPage
        }

        fun sortModelsCatalog(models: List<GeminiModelInfo>): List<GeminiModelInfo> {
            return models
                .distinctBy { it.id }
                .sortedWith(
                    compareByDescending<GeminiModelInfo> { it.majorVersion }
                        .thenByDescending { it.minorVersion }
                        .thenBy { it.isPreviewOrExp }
                        .thenByDescending { it.outputTokenLimit }
                        .thenBy { it.id },
                )
        }

        fun buildOrderedCandidates(
            catalog: List<GeminiModelInfo>,
            cooldowns: Map<String, GeminiModelCooldown>,
            qualityMode: SubtitleQualityMode,
            nowMs: Long = System.currentTimeMillis(),
        ): List<GeminiModelInfo> {
            val baseModels = sortModelsCatalog(catalog.ifEmpty { COLD_START_SEEDS })
            val tierOrder = when (qualityMode) {
                SubtitleQualityMode.FAST -> listOf(
                    GeminiModelTier.FLASH_LITE,
                    GeminiModelTier.FLASH,
                    GeminiModelTier.NORMAL,
                )
                SubtitleQualityMode.QUALITY -> listOf(
                    GeminiModelTier.NORMAL,
                    GeminiModelTier.FLASH,
                    GeminiModelTier.FLASH_LITE,
                )
            }
            val ordered = ArrayList<GeminiModelInfo>(baseModels.size)
            for (tier in tierOrder) {
                val matching = baseModels.filter { it.tier == tier }
                for (m in matching) {
                    val cd = cooldowns[m.id]
                    if (cd == null || cd.expiresAtMs <= nowMs) {
                        ordered.add(m)
                    }
                }
            }
            return ordered
        }

        fun parseRetryCooldownMs(
            httpCode: Int,
            errorBody: String,
            retryAfterHeader: String?,
        ): Pair<GeminiCooldownReason, Long>? {
            val lower = errorBody.lowercase()
            if (httpCode == 400 && (
                    lower.contains("billing") ||
                        lower.contains("free tier") ||
                        lower.contains("not supported") ||
                        lower.contains("modality") ||
                        lower.contains("paid") ||
                        lower.contains("permission")
                    )
            ) {
                return GeminiCooldownReason.PAID_OR_UNAVAILABLE to PAID_COOLDOWN_MS
            }
            if (httpCode == 403) {
                return GeminiCooldownReason.PAID_OR_UNAVAILABLE to PAID_COOLDOWN_MS
            }
            if (httpCode == 429 || lower.contains("resource_exhausted")) {
                val headerSec = retryAfterHeader?.trim()?.toLongOrNull()
                val bodySec = RETRY_SEC_REGEX.find(errorBody)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.toLong()
                val explicitMs = ((headerSec ?: bodySec)?.coerceIn(5L, 3600L))?.times(1000L)
                val cooldownMs = when {
                    explicitMs != null -> explicitMs
                    lower.contains("perday") || lower.contains("per_day") || lower.contains("daily") ->
                        DAILY_RATE_LIMIT_COOLDOWN_MS
                    else -> DEFAULT_RATE_LIMIT_COOLDOWN_MS
                }
                return GeminiCooldownReason.RATE_LIMITED to cooldownMs
            }
            return null
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val isRefreshing = AtomicBoolean(false)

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

    val cacheFlow = stateStore.geminiRegistry

    suspend fun ensureFreshIfWeeklyDue(apiKey: String) {
        val current = stateStore.geminiRegistry.value
        val now = System.currentTimeMillis()
        if (current.models.isEmpty() || (now - current.lastSyncMs) >= WEEKLY_SYNC_INTERVAL_MS) {
            refreshCatalog(apiKey, force = false)
        }
    }

    suspend fun refreshCatalog(
        apiKey: String,
        force: Boolean = true,
    ): Result<GeminiRegistryCache> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Google AI Studio API key is empty."))
        }
        val current = stateStore.geminiRegistry.value
        val now = System.currentTimeMillis()
        if (!force && current.models.isNotEmpty() && (now - current.lastSyncMs) < WEEKLY_SYNC_INTERVAL_MS) {
            return@withContext Result.success(current)
        }
        if (!isRefreshing.compareAndSet(false, true)) {
            return@withContext Result.success(stateStore.geminiRegistry.value)
        }
        try {
            val allModels = ArrayList<GeminiModelInfo>()
            var pageToken: String? = null
            var pages = 0
            do {
                currentCoroutineContext().ensureActive()
                val url = buildString {
                    append(MODELS_URL)
                    append("?pageSize=200")
                    if (!pageToken.isNullOrBlank()) {
                        append("&pageToken=").append(pageToken)
                    }
                }
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("x-goog-api-key", trimmedKey)
                    .header("Accept", "application/json")
                    .build()
                val bodyStr = httpClient.executeCancellable(req).use { resp ->
                    val txt = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Gemini models list HTTP ${resp.code}: ${txt.take(240)}")
                    }
                    txt
                }
                val (pageModels, nextToken) = parseModelsJsonCatalog(bodyStr, json)
                allModels.addAll(pageModels)
                pageToken = nextToken
                pages++
            } while (!pageToken.isNullOrBlank() && pages < 5)

            currentCoroutineContext().ensureActive()
            val sorted = sortModelsCatalog(allModels)
            var updated = stateStore.geminiRegistry.value
            stateStore.updateGeminiRegistry { prev ->
                val cleanedCooldowns = prev.cooldowns.filterValues { it.expiresAtMs > System.currentTimeMillis() }
                updated = prev.copy(
                    models = sorted,
                    lastSyncMs = System.currentTimeMillis(),
                    cooldowns = cleanedCooldowns,
                )
                updated
            }
            AppLogger.i(TAG, "Synced ${sorted.size} Gemini models from v1beta/models")
            Result.success(updated)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Gemini model registry sync failed: ${t.message}")
            Result.failure(t)
        } finally {
            isRefreshing.set(false)
        }
    }

    fun getOrderedCandidates(qualityMode: SubtitleQualityMode): List<GeminiModelInfo> {
        val snap = stateStore.geminiRegistry.value
        return buildOrderedCandidates(
            catalog = snap.models,
            cooldowns = snap.cooldowns,
            qualityMode = qualityMode,
            nowMs = System.currentTimeMillis(),
        )
    }

    fun recordModelFailure(
        modelId: String,
        httpCode: Int,
        errorBody: String,
        retryAfterHeader: String? = null,
    ) {
        val parsed = parseRetryCooldownMs(httpCode, errorBody, retryAfterHeader) ?: return
        val now = System.currentTimeMillis()
        val expires = now + parsed.second
        stateStore.updateModelCooldown(
            modelId,
            GeminiModelCooldown(
                reason = parsed.first,
                expiresAtMs = expires,
                detail = "HTTP $httpCode",
            ),
        )
        AppLogger.w(TAG, "Placed Gemini model '$modelId' on ${parsed.first} cooldown for ${parsed.second / 1000}s (HTTP $httpCode)")
    }
}
