package com.subcolab.android.colab

import android.util.Base64
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
data class RuntimeProxyInfo(
    val token: String,
    val tokenExpiresInSeconds: Int = 3600,
    val url: String,
)

@Serializable
data class ColabRuntimeSession(
    val endpoint: String,
    val accelerator: String = "T4",
    val proxyUrl: String,
    val proxyToken: String,
    val notebookHash: String,
    var kernelId: String? = null,
    var sessionId: String? = null,
    val isFreshlyAllocated: Boolean = false,
    var lastVerifiedAtMs: Long = 0L,
)

class ColabConnectionLostException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

class ColabFatalKernelCrashException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/**
 * Headless Google Colab T4 GPU Client in pure Kotlin following googlecolab/google-colab-cli.
 * Uses HTTP/1.1 with generous REST timeouts (60s connect / 150s read / 150s write / 165s call)
 * matching Python requests so free-tier T4 VM spin-up (45-120s) never times out prematurely,
 * dedicated fast probe/abort clients so reachability checks and cancellations never stall,
 * single-flight warmMutex pre-warming so boot/share shares reuse the same T4 allocation,
 * and a dedicated WebSocket client with readTimeout=0, callTimeout=0, and pingInterval=0
 * (relying on colab_worker.py's 20s @@SUBCOLAB_HEARTBEAT@@).
 */
class ColabClient(
    private val authManager: ColabTokenProvider,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .writeTimeout(150, TimeUnit.SECONDS)
        .callTimeout(165, TimeUnit.SECONDS)
        .build(),
) {
    private class TransientColabAssignException(
        val statusCode: Int,
        message: String,
    ) : IOException(message)

    private class ColabTokenRefreshedException : RuntimeException("Colab OAuth token refreshed")

    private class ColabQuotaDeniedException(
        val outcome: Int,
        message: String,
    ) : IllegalStateException(message)

    companion object {
        private const val TAG = "ColabClient"
        private const val COLAB_DOMAIN = "https://colab.research.google.com"
        private const val TUN_ENDPOINT = "/tun/m"
        private const val XSSI_PREFIX = ")]}'\n"
        private const val AGENT_HEADER = "X-Colab-Client-Agent"
        private const val AGENT_VALUE = "colab-cli"
        private const val XSRF_HEADER = "X-Goog-Colab-Token"
        private const val PROXY_TOKEN_HEADER = "X-Colab-Runtime-Proxy-Token"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val ipv4FirstDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
        }

        private val ANSI_ESCAPE_REGEX = Regex("\\u001B\\[[;?0-9]*[ -/]*[@-~]")
        const val DEFAULT_FAILURE_TAIL_LINES = 30

        internal fun stripAnsiCodes(input: String): String =
            if ('\u001B' in input) ANSI_ESCAPE_REGEX.replace(input, "") else input

        /**
         * Bounded rolling buffer of recent stdout/stderr lines emitted by the Colab Python kernel.
         */
        internal class OutputTailBuffer(private val maxLines: Int = DEFAULT_FAILURE_TAIL_LINES) {
            private val lines = ArrayDeque<String>(maxLines.coerceAtLeast(1))

            @Synchronized
            fun addLine(rawLine: String) {
                val cleaned = stripAnsiCodes(rawLine).trimEnd('\r')
                if (cleaned.isBlank()) return
                val limit = maxLines.coerceAtLeast(1)
                if (lines.size >= limit) lines.removeFirst()
                lines.addLast(cleaned.take(360))
            }

            @Synchronized
            fun snapshot(): List<String> = lines.toList()
        }

        /**
         * Formats a diagnostic failure message combining the error header (e.g. `SystemExit: 1`),
         * ANSI-stripped Jupyter traceback lines, and the recent stdout/stderr tail.
         */
        internal fun formatExecutionFailureMessage(
            errorSummary: String,
            tracebackLines: List<String>,
            outputTailLines: List<String>,
            maxLines: Int = DEFAULT_FAILURE_TAIL_LINES,
        ): String {
            val cleanSummary = stripAnsiCodes(errorSummary).trim().ifBlank { "Colab worker failed" }
            val limit = maxLines.coerceIn(5, 60)
            val cleanTb = tracebackLines
                .flatMap { stripAnsiCodes(it).lineSequence() }
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }
                .takeLast(limit)
            val cleanTail = outputTailLines
                .flatMap { stripAnsiCodes(it).lineSequence() }
                .map { it.trimEnd() }
                .filter { it.isNotBlank() && !it.startsWith("@@SUBCOLAB_HEARTBEAT@@") }
                .takeLast(limit)

            return buildString {
                append(cleanSummary)
                if (cleanTb.isNotEmpty()) {
                    append("\n--- Python traceback ---\n")
                    append(cleanTb.joinToString("\n"))
                }
                if (cleanTail.isNotEmpty()) {
                    append("\n--- Output tail ---\n")
                    append(cleanTail.joinToString("\n"))
                }
            }
        }

        internal fun isFatalKernelOrWorkerFailureMessage(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            val lower = message.lowercase()
            return lower.contains("kernel entered restarting state") ||
                lower.contains("kernel entered dead state") ||
                lower.contains("sigkill") ||
                lower.contains("sigsegv") ||
                lower.contains("exit=-9") ||
                lower.contains("exit=-11") ||
                lower.contains("returncode=-9") ||
                lower.contains("returncode=-11")
        }

        internal fun shouldRetryOnSameVm(error: Throwable): Boolean {
            if (error is CancellationException) return false
            if (error is ColabAuthRequiredException) return false
            if (error is ColabFatalKernelCrashException) return false
            if (isFatalKernelOrWorkerFailureMessage(error.message)) return false
            return error is ColabConnectionLostException
        }

        internal fun shouldAllocateReplacementVmOnRetry(error: Throwable): Boolean = false

        internal fun parseDirectoryFileSizesFromContentsJson(rawJson: String): Map<String, Long> {
            return runCatching {
                val root = json.parseToJsonElement(rawJson).jsonObject
                if (root["type"]?.jsonPrimitive?.content != "directory") return@runCatching emptyMap()
                val arr = root["content"]?.jsonArray ?: return@runCatching emptyMap()
                val out = HashMap<String, Long>(arr.size)
                for (el in arr) {
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: continue
                    val type = runCatching { obj["type"]?.jsonPrimitive?.content }.getOrNull()
                    if (type != "file") continue
                    val name = runCatching { obj["name"]?.jsonPrimitive?.content }.getOrNull()?.trim().orEmpty()
                    val size = runCatching { obj["size"]?.jsonPrimitive?.content?.toLongOrNull() }.getOrNull()
                    if (name.isNotEmpty() && size != null && size >= 0L) {
                        out[name] = size
                    }
                }
                out
            }.getOrDefault(emptyMap())
        }

        internal fun shouldSkipExistingUpload(
            remoteFileName: String,
            localFileSizeBytes: Long,
            existingRemoteSizes: Map<String, Long>,
        ): Boolean {
            if (localFileSizeBytes <= 0L) return false
            val remoteSize = existingRemoteSizes[remoteFileName] ?: return false
            return remoteSize == localFileSizeBytes
        }

        fun sanitizeColabErrorBody(statusCode: Int, raw: String): String {
            if (statusCode == 401) return COLAB_AUTH_REQUIRED_MESSAGE
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "Colab request failed (HTTP $statusCode)."
            val looksHtml = trimmed.startsWith("<!", ignoreCase = true) ||
                trimmed.contains("<html", ignoreCase = true) ||
                trimmed.contains("<body", ignoreCase = true)
            val normalized = if (looksHtml) {
                trimmed.replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            } else {
                trimmed.replace(Regex("\\s+"), " ").trim()
            }
            val concise = normalized.take(160).trim()
            return if (concise.isBlank() || (looksHtml && concise.startsWith("401"))) {
                "Colab request failed (HTTP $statusCode)."
            } else {
                concise
            }
        }

        fun isColabAuthError(t: Throwable?): Boolean {
            var cur = t
            while (cur != null) {
                if (cur is ColabAuthRequiredException) return true
                val msg = cur.message.orEmpty()
                if (msg.contains("Sign in to Google Colab", ignoreCase = true) ||
                    msg.contains("Not signed in to Google Colab", ignoreCase = true) ||
                    msg.contains("Colab session expired", ignoreCase = true)
                ) {
                    return true
                }
                cur = cur.cause
            }
            return false
        }

        fun validateWorkerEnvForExecution(envVars: Map<String, String>) {
            if (envVars.isEmpty()) return
            val isWorkerRun = envVars.containsKey("SUBCOLAB_VIDEO_URL") ||
                envVars.containsKey("SUBCOLAB_LOCAL_AUDIO") ||
                envVars.containsKey("SUBCOLAB_DOWNLOAD_MP4_ONLY")
            if (!isWorkerRun) return

            val videoUrl = envVars["SUBCOLAB_VIDEO_URL"]?.trim().orEmpty()
            val localAudio = envVars["SUBCOLAB_LOCAL_AUDIO"]?.trim().orEmpty()
            val downloadMp4Only = envVars["SUBCOLAB_DOWNLOAD_MP4_ONLY"]?.equals("True", ignoreCase = true) == true
            val streamingQueue = envVars["SUBCOLAB_STREAMING_QUEUE"]?.equals("True", ignoreCase = true) == true
            val colabChunkStream = envVars["SUBCOLAB_COLAB_CHUNK_STREAM"]?.equals("True", ignoreCase = true) == true

            if (downloadMp4Only && videoUrl.isBlank()) {
                throw IllegalStateException("Cannot export MP4 on Colab: SUBCOLAB_VIDEO_URL is blank.")
            }
            if (!downloadMp4Only && !streamingQueue && !colabChunkStream && videoUrl.isBlank() && localAudio.isBlank()) {
                throw IllegalStateException(
                    "Cannot start Colab worker without a video URL or extracted audio source.",
                )
            }
        }

        /**
         * Extracts the parent directory path for a remote Jupyter Contents API upload path.
         * Returns "" for root-level files (e.g. "part_0.opus"), and returns the directory
         * for BOTH single-level ("subcolab_abook_1/part_0.opus" -> "subcolab_abook_1")
         * and nested ("a/b/part_0.opus" -> "a/b") paths, preventing Jupyter Errno 2 errors.
         */
        fun extractParentDirForUpload(remotePath: String): String {
            val clean = remotePath.trim().trim('/')
            val slashIdx = clean.lastIndexOf('/')
            return if (slashIdx > 0) clean.substring(0, slashIdx) else ""
        }

        fun shouldEnsureDirectory(remotePath: String): Boolean =
            extractParentDirForUpload(remotePath).isNotBlank()
    }

    private val warmMutex = Mutex()

    @Volatile
    private var lastDnsFailureAtMs: Long = 0L

    private fun Throwable.isDnsResolutionFailure(): Boolean {
        var cur: Throwable? = this
        while (cur != null) {
            if (cur is UnknownHostException) return true
            cur = cur.cause
        }
        return false
    }

    // Fast HTTP/1.1 control-plane client for /assignments and /api/kernels management
    private val controlHttpClient: OkHttpClient = httpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    // Short-timeout probe client so stale Jupyter proxy URLs fail fast instead of stalling 20s+ per probe
    private val probeHttpClient: OkHttpClient = httpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    // Short-timeout abort/cancel client so Cancel and Stop GPU actions return promptly
    private val abortHttpClient: OkHttpClient = httpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(false)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    // Dedicated non-pooled HTTP/1.1 client for /tun/m/assign matching google-colab-cli timeouts (60s/150s/150s/165s)
    private val assignHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .writeTimeout(150, TimeUnit.SECONDS)
        .callTimeout(165, TimeUnit.SECONDS)
        .build()

    // Dedicated WebSocket client: readTimeout=0, callTimeout=0, and pingInterval=0 so active Whisper runs never time out
    private val wsHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .pingInterval(0, TimeUnit.SECONDS)
        .build()

    // HTTP/1.1 streaming client for large remote file downloads from Colab runtime proxy
    private val mediaHttpClient: OkHttpClient = httpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun OkHttpClient.executeCancellable(request: Request): Response {
        return suspendCancellableCoroutine { cont ->
            val call = newCall(request)
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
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

    @Volatile
    var activeSession: ColabRuntimeSession? = null
        private set

    fun clearLocalSession() {
        activeSession = null
    }

    fun uuidToWebSafeBase64(uuid: UUID): String {
        val transformed = uuid.toString().replace("-", "_")
        val paddingCount = (44 - transformed.length).coerceAtLeast(0)
        return transformed + ".".repeat(paddingCount)
    }

    private fun stripXssi(body: String): String {
        return if (body.startsWith(XSSI_PREFIX)) body.removePrefix(XSSI_PREFIX) else body
    }

    private fun parseColabOutcome(raw: String): Int? = runCatching {
        val cleaned = stripXssi(raw).trim()
        if (!cleaned.startsWith("{")) return@runCatching null
        json.parseToJsonElement(cleaned).jsonObject["outcome"]?.jsonPrimitive?.content?.toIntOrNull()
    }.getOrNull()

    @Volatile
    private var lastPrefetchedModelKey: String? = null

    suspend fun prewarmIfSignedIn(modelId: String = "large-v3"): ColabRuntimeSession? {
        if (!authManager.isSignedIn()) return null
        val session = ensureWarmT4Runtime { msg ->
            AppLogger.i(TAG, "Prewarm: $msg")
        }
        runCatching { prefetchModelAsync(session, modelId) }
            .onFailure { AppLogger.w(TAG, "Background model prefetch skipped: ${it.message}") }
        return session
    }

    private suspend fun prefetchModelAsync(session: ColabRuntimeSession, modelId: String) {
        if (!com.subcolab.android.model.AiModelCatalog.isFasterWhisperAdapter(modelId)) {
            AppLogger.i(TAG, "Skipping faster-whisper prefetch for non-Whisper ASR adapter: $modelId")
            return
        }
        val cleanModel = com.subcolab.android.model.AiModelCatalog.toWorkerFasterWhisperArg(modelId)
        val key = "${session.endpoint}|$cleanModel"
        if (lastPrefetchedModelKey == key) return
        lastPrefetchedModelKey = key

        val safeModel = cleanModel.replace("\\", "").replace("'", "")
        val launcherScript = """
import os, subprocess, sys
pidfile = '/content/.subcolab_prefetch.pid'
if os.path.isfile(pidfile):
    try:
        pid = int(open(pidfile).read().strip())
        os.kill(pid, 0)
        raise SystemExit(0)
    except SystemExit:
        raise
    except Exception:
        pass
code = r'''
import glob, os, shutil, subprocess, sys
pidfile = '/content/.subcolab_prefetch.pid'
stagefile = '/content/.subcolab_prefetch_stage'
deps_marker = '/content/.subcolab_deps_ok'
model_cache = '/content/whisper_models'
model_id = '$safeModel'
def _write_stage(s):
    try:
        with open(stagefile, 'w') as sf:
            sf.write(s)
    except OSError:
        pass
try:
    with open(pidfile, 'w') as f:
        f.write(str(os.getpid()))
    _write_stage('packages')
    os.makedirs(model_cache, exist_ok=True)
    need_install = False
    try:
        import faster_whisper, av, hf_transfer  # noqa
        if int(str(getattr(av, '__version__', '99')).split('.', 1)[0]) >= 18:
            need_install = True
    except Exception:
        need_install = True
    if need_install:
        pkgs = ['faster-whisper', 'av<18', 'ctranslate2', 'hf_transfer']
        uv = shutil.which('uv')
        cmd = [uv, 'pip', 'install', '--system', '-q', *pkgs] if uv else [sys.executable, '-m', 'pip', 'install', '-q', *pkgs]
        subprocess.run(cmd, check=False)
    try:
        open(deps_marker, 'w').close()
    except OSError:
        pass
    _write_stage(f'model:{model_id}')
    cached = any(glob.glob(os.path.join(d, '**', 'model.bin'), recursive=True) for d in glob.glob(os.path.join(model_cache, f'*{model_id}*')))
    if not cached:
        os.environ['HF_HUB_ENABLE_HF_TRANSFER'] = '1'
        os.environ['HF_HUB_DISABLE_IMPLICIT_TOKEN'] = '1'
        os.environ.setdefault('HF_HUB_ETAG_TIMEOUT', '15')
        os.environ.setdefault('HF_HUB_DOWNLOAD_TIMEOUT', '30')
        from faster_whisper.utils import download_model
        try:
            download_model(model_id, cache_dir=model_cache, local_files_only=False)
        except Exception:
            os.environ['HF_HUB_ENABLE_HF_TRANSFER'] = '0'
            download_model(model_id, cache_dir=model_cache, local_files_only=False)
finally:
    for p in (pidfile, stagefile):
        try:
            if os.path.isfile(p):
                os.remove(p)
        except OSError:
            pass
'''
log_f = open('/content/.subcolab_prefetch.log', 'w')
proc = subprocess.Popen([sys.executable, '-c', code], stdout=log_f, stderr=subprocess.STDOUT, start_new_session=True)
print('SUBCOLAB_PREFETCH_STARTED', proc.pid)
""".trimIndent()

        AppLogger.i(TAG, "Triggering detached Colab model pre-fetch for $cleanModel on ${session.endpoint}")
        executeOnRuntime(
            session = session,
            workerScript = launcherScript,
            envVars = emptyMap(),
            onOutputLine = { line -> AppLogger.d(TAG, "Prefetch: $line") },
        )
    }

    suspend fun ensureWarmT4Runtime(
        onStatus: (String) -> Unit,
    ): ColabRuntimeSession = withContext(Dispatchers.IO) {
        warmMutex.withLock {
            activeSession?.let { existing ->
                val nowMs = System.currentTimeMillis()
                if (nowMs - existing.lastVerifiedAtMs < 15_000L || isProxyReachable(existing, tries = 2)) {
                    existing.lastVerifiedAtMs = System.currentTimeMillis()
                    onStatus("Reusing warm Colab ${existing.accelerator} GPU runtime (${existing.endpoint.take(12)})...")
                    return@withLock existing
                } else {
                    activeSession = null
                }
            }

            val tokenRef = AtomicReference(authManager.getValidAccessToken())
            val allowAuthRefresh = AtomicBoolean(true)
            val existingList = listAssignments(tokenRef, allowAuthRefresh)
            val staleEndpoints = HashSet<String>()
            val orderedCandidates = existingList.sortedByDescending {
                it.accelerator.equals("T4", ignoreCase = true)
            }

            for (candidate in orderedCandidates) {
                currentCoroutineContext().ensureActive()
                val session = ColabRuntimeSession(
                    endpoint = candidate.endpoint,
                    accelerator = candidate.accelerator,
                    proxyUrl = candidate.proxyUrl.trimEnd('/'),
                    proxyToken = candidate.proxyToken,
                    notebookHash = uuidToWebSafeBase64(UUID.randomUUID()),
                    isFreshlyAllocated = false,
                )
                val reachable = isProxyReachable(session, tries = 3)
                currentCoroutineContext().ensureActive()
                if (reachable) {
                    session.lastVerifiedAtMs = System.currentTimeMillis()
                    activeSession = session
                    onStatus("Connected to existing Colab ${session.accelerator} runtime.")
                    return@withLock session
                } else {
                    AppLogger.i(TAG, "Unassigning unreachable Colab runtime ${session.endpoint}")
                    staleEndpoints.add(session.endpoint)
                    runCatching { unassign(session.endpoint) }
                }
            }

            onStatus("Booting fresh Google Colab T4 GPU runtime...")
            AppLogger.i(TAG, "Allocating fresh Colab T4 GPU runtime")
            val session = allocateFreshT4(tokenRef, allowAuthRefresh, staleEndpoints, onStatus)
            AppLogger.i(TAG, "T4 runtime assigned: ${session.endpoint} (fresh=${session.isFreshlyAllocated})")
            if (session.isFreshlyAllocated) {
                onStatus("T4 GPU allocated — waiting for Jupyter runtime...")
                val ready = waitForRuntimeReady(session)
                AppLogger.i(TAG, "Fresh T4 Jupyter readiness check: ready=$ready endpoint=${session.endpoint}")
            }
            session.lastVerifiedAtMs = System.currentTimeMillis()
            lastDnsFailureAtMs = 0L
            activeSession = session
            session
        }
    }

    private suspend fun refreshTokenOrFailAuth(): String {
        return try {
            authManager.forceRefreshAccessToken()
        } catch (ce: CancellationException) {
            throw ce
        } catch (auth: ColabAuthRequiredException) {
            activeSession = null
            throw auth
        }
    }

    private fun failUnauthorized(): Nothing {
        activeSession = null
        authManager.markSessionExpired(COLAB_AUTH_REQUIRED_MESSAGE)
        throw ColabAuthRequiredException(COLAB_AUTH_REQUIRED_MESSAGE)
    }

    private suspend fun waitForRuntimeReady(
        session: ColabRuntimeSession,
        timeoutMs: Long = 35_000L,
    ): Boolean {
        val deadlineMs = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadlineMs) {
            currentCoroutineContext().ensureActive()
            if (isProxyReachable(session, tries = 1)) return true
            delay(600L)
        }
        return false
    }

    private suspend fun allocateFreshT4(
        tokenRef: AtomicReference<String>,
        allowAuthRefresh: AtomicBoolean,
        staleEndpoints: Set<String>,
        onStatus: (String) -> Unit,
    ): ColabRuntimeSession {
        // Generate nbh ONCE per allocation call so retries query/confirm the SAME VM instead of abandoning it
        val nbh = uuidToWebSafeBase64(UUID.randomUUID())
        val assignUrl = "$COLAB_DOMAIN$TUN_ENDPOINT/assign?nbh=${urlEncode(nbh)}&variant=GPU&accelerator=T4&authuser=0"
        val hadRecentDnsFailure = (System.currentTimeMillis() - lastDnsFailureAtMs) < 5_000L
        var lastError: Throwable? = null
        var attempt = 0

        while (attempt <= 2) {
            try {
                if (attempt > 0) {
                    val currentAssignments = listAssignments(tokenRef, allowAuthRefresh)
                    val adopted = currentAssignments.firstOrNull {
                        it.endpoint !in staleEndpoints && it.accelerator.equals("T4", ignoreCase = true)
                    } ?: currentAssignments.firstOrNull { it.endpoint !in staleEndpoints }
                    if (adopted != null) {
                        val adoptedSession = ColabRuntimeSession(
                            endpoint = adopted.endpoint,
                            accelerator = adopted.accelerator,
                            proxyUrl = adopted.proxyUrl.trimEnd('/'),
                            proxyToken = adopted.proxyToken,
                            notebookHash = nbh,
                            isFreshlyAllocated = true,
                        )
                        if (isProxyReachable(adoptedSession, tries = 2)) {
                            AppLogger.i(TAG, "Adopted T4 runtime ${adopted.endpoint} via /assignments on retry $attempt")
                            onStatus("Connected to newly provisioned Colab ${adoptedSession.accelerator} runtime.")
                            return adoptedSession
                        }
                    }
                }

                onStatus(
                    if (attempt == 0) {
                        "Requesting Colab T4 GPU slot..."
                    } else {
                        "Checking Colab T4 GPU allocation status (retry $attempt/2)..."
                    },
                )

                val getBody: String
                while (true) {
                    val getReq = Request.Builder()
                        .url(assignUrl)
                        .get()
                        .header("Connection", "close")
                        .header("Authorization", "Bearer ${tokenRef.get()}")
                        .header("Accept", "application/json")
                        .header(AGENT_HEADER, AGENT_VALUE)
                        .build()

                    val maybeGetBody: String? = assignHttpClient.executeCancellable(getReq).use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        if (resp.code == 401) {
                            if (allowAuthRefresh.compareAndSet(true, false)) {
                                AppLogger.w(TAG, "Colab GET /assign returned 401 — refreshing OAuth access token and retrying...")
                                null
                            } else {
                                failUnauthorized()
                            }
                        } else if (resp.code == 502 || resp.code == 503 || resp.code == 504) {
                            throw TransientColabAssignException(
                                resp.code,
                                "Colab assign GET gateway error (${resp.code}): ${sanitizeColabErrorBody(resp.code, raw)}",
                            )
                        } else if (!resp.isSuccessful) {
                            throw IllegalStateException(
                                "Colab assign GET failed (${resp.code}): ${sanitizeColabErrorBody(resp.code, raw)}",
                            )
                        } else {
                            stripXssi(raw)
                        }
                    }
                    if (maybeGetBody == null) {
                        tokenRef.set(refreshTokenOrFailAuth())
                        continue
                    }
                    getBody = maybeGetBody
                    break
                }

                val getObj = json.parseToJsonElement(getBody).jsonObject
                if (getObj.containsKey("runtimeProxyInfo")) {
                    AppLogger.i(TAG, "Colab GET /assign returned runtimeProxyInfo immediately for nbh=${nbh.take(12)} (attempt=$attempt)")
                    return parseAssignedSession(getObj, nbh, isFresh = attempt > 0)
                }

                val xsrfToken = getObj["token"]?.jsonPrimitive?.content
                    ?: throw IllegalStateException("Missing XSRF token from Colab /assign response")

                onStatus("Confirming Colab T4 GPU allocation (free-tier VMs may take up to 2 min)...")
                val postReq = Request.Builder()
                    .url(assignUrl)
                    .post(ByteArray(0).toRequestBody(null))
                    .header("Connection", "close")
                    .header("Authorization", "Bearer ${tokenRef.get()}")
                    .header("Accept", "application/json")
                    .header(AGENT_HEADER, AGENT_VALUE)
                    .header(XSRF_HEADER, xsrfToken)
                    .build()

                return coroutineScope {
                    val winner = CompletableDeferred<ColabRuntimeSession>()
                    val postTransientFailure = AtomicReference<Pair<Long, Throwable>?>(null)

                    val postJob = launch {
                        try {
                            val postBody = assignHttpClient.executeCancellable(postReq).use { resp ->
                                val raw = resp.body?.string().orEmpty()
                                if (resp.code == 401) {
                                    if (allowAuthRefresh.compareAndSet(true, false)) {
                                        AppLogger.w(TAG, "Colab POST /assign returned 401 — refreshing OAuth access token...")
                                        tokenRef.set(refreshTokenOrFailAuth())
                                        throw ColabTokenRefreshedException()
                                    } else {
                                        failUnauthorized()
                                    }
                                }
                                if (resp.code == 412) {
                                    throw IllegalStateException("Too many active Colab sessions (412). Free a session in Colab and retry.")
                                }
                                val outcome = parseColabOutcome(raw)
                                if (outcome == 2 || outcome == 5) {
                                    throw ColabQuotaDeniedException(
                                        outcome = outcome,
                                        message = "Google Colab free T4 GPU quota reached or temporarily busy (outcome=$outcome). Please wait for Colab's cooldown, close other Colab sessions, or switch Google accounts in Settings.",
                                    )
                                }
                                if (resp.code == 502 || resp.code == 503 || resp.code == 504) {
                                    throw TransientColabAssignException(
                                        resp.code,
                                        "Colab gateway temporarily busy (${resp.code}).",
                                    )
                                }
                                if (!resp.isSuccessful) {
                                    throw IllegalStateException(
                                        "Colab T4 GPU allocation failed (${resp.code}): ${sanitizeColabErrorBody(resp.code, raw)}",
                                    )
                                }
                                stripXssi(raw)
                            }
                            val parsed = parseAssignedSession(json.parseToJsonElement(postBody).jsonObject, nbh, isFresh = true)
                            winner.complete(parsed)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (auth: ColabAuthRequiredException) {
                            winner.completeExceptionally(auth)
                        } catch (refreshed: ColabTokenRefreshedException) {
                            winner.completeExceptionally(refreshed)
                        } catch (t: Throwable) {
                            val isTransient = t is SocketTimeoutException ||
                                t is TransientColabAssignException ||
                                t is IOException
                            if (isTransient) {
                                // Do not kill watcherJob immediately: Colab often already created the VM and exposes it on /assignments
                                AppLogger.w(TAG, "POST /assign transient error (${t.message}); giving /assignments watcher 15s grace to adopt VM")
                                postTransientFailure.compareAndSet(null, System.currentTimeMillis() to t)
                            } else {
                                winner.completeExceptionally(t)
                            }
                        }
                    }

                    // Poll /assignments early (1.5s delay, then every 2s) so slow POST responses adopt provisioned VMs right away
                    val watcherJob = launch {
                        delay(1_500L)
                        while (!winner.isCompleted) {
                            val current = try {
                                listAssignments(tokenRef, allowAuthRefresh)
                            } catch (auth: ColabAuthRequiredException) {
                                winner.completeExceptionally(auth)
                                return@launch
                            }
                            val found = current.firstOrNull {
                                it.endpoint !in staleEndpoints && it.accelerator.equals("T4", ignoreCase = true)
                            } ?: current.firstOrNull { it.endpoint !in staleEndpoints }
                            if (found != null) {
                                val adopted = ColabRuntimeSession(
                                    endpoint = found.endpoint,
                                    accelerator = found.accelerator,
                                    proxyUrl = found.proxyUrl.trimEnd('/'),
                                    proxyToken = found.proxyToken,
                                    notebookHash = nbh,
                                    isFreshlyAllocated = true,
                                )
                                if (winner.complete(adopted)) {
                                    AppLogger.i(TAG, "Adopted T4 runtime ${found.endpoint} via /assignments watcher")
                                    return@launch
                                }
                            }
                            val transientFail = postTransientFailure.get()
                            if (transientFail != null && System.currentTimeMillis() - transientFail.first >= 15_000L) {
                                winner.completeExceptionally(transientFail.second)
                                return@launch
                            }
                            delay(2_000L)
                        }
                    }

                    try {
                        winner.await()
                    } finally {
                        watcherJob.cancel()
                        postJob.cancel()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (auth: ColabAuthRequiredException) {
                throw auth
            } catch (_: ColabTokenRefreshedException) {
                continue
            } catch (t: Throwable) {
                lastError = t
                if (t.isDnsResolutionFailure()) {
                    lastDnsFailureAtMs = System.currentTimeMillis()
                    AppLogger.w(TAG, "T4 allocation DNS failure on attempt ${attempt + 1} for nbh=${nbh.take(12)}: ${t.message}")
                    if (attempt == 0 && !hadRecentDnsFailure) {
                        onStatus("DNS unreachable for colab.research.google.com — retrying once in 2.5s...")
                        delay(2_500L)
                        attempt++
                        continue
                    }
                    throw ColabConnectionLostException(
                        "No internet or DNS unavailable (cannot resolve colab.research.google.com). Check Wi-Fi or mobile data and retry.",
                        t,
                    )
                }
                if (t is ColabQuotaDeniedException) {
                    AppLogger.w(TAG, "Colab T4 quota/capacity denied (outcome=${t.outcome}) on attempt ${attempt + 1} for nbh=${nbh.take(12)}")
                    if (attempt == 0) {
                        onStatus("Colab T4 GPUs are currently busy — retrying once in 5s...")
                        delay(5_000L)
                        attempt++
                        continue
                    }
                    throw t
                }
                val isRetryable = t is SocketTimeoutException ||
                    t is TransientColabAssignException ||
                    t is IOException
                AppLogger.w(TAG, "T4 allocation attempt ${attempt + 1} failed for nbh=${nbh.take(12)} (retryable=$isRetryable)", t)
                if (isRetryable && attempt < 2) {
                    val backoffSec = if (attempt == 0) 6L else 12L
                    onStatus("Colab T4 allocation delayed — waiting ${backoffSec}s to recover VM (${t.message ?: "timeout"})...")
                    delay(backoffSec * 1_000L)
                    attempt++
                } else {
                    throw t
                }
            }
        }
        throw lastError ?: IllegalStateException("Colab T4 GPU allocation failed.")
    }

    private fun parseAssignedSession(
        obj: JsonObject,
        nbh: String,
        isFresh: Boolean,
    ): ColabRuntimeSession {
        val endpoint = obj["endpoint"]?.jsonPrimitive?.content
            ?: throw IllegalStateException("Missing endpoint in Colab assignment")
        val accelerator = obj["accelerator"]?.jsonPrimitive?.content ?: "T4"
        val proxyInfo = obj["runtimeProxyInfo"]?.jsonObject
            ?: throw IllegalStateException("Missing runtimeProxyInfo in Colab assignment")
        val proxyUrl = proxyInfo["url"]?.jsonPrimitive?.content?.trimEnd('/')
            ?: throw IllegalStateException("Missing proxy url in Colab assignment")
        val proxyToken = proxyInfo["token"]?.jsonPrimitive?.content
            ?: throw IllegalStateException("Missing proxy token in Colab assignment")
        return ColabRuntimeSession(
            endpoint = endpoint,
            accelerator = accelerator,
            proxyUrl = proxyUrl,
            proxyToken = proxyToken,
            notebookHash = nbh,
            isFreshlyAllocated = isFresh,
        )
    }

    private data class ListedAssignmentLite(
        val endpoint: String,
        val accelerator: String,
        val proxyUrl: String,
        val proxyToken: String,
    )

    private suspend fun listAssignments(
        tokenRef: AtomicReference<String>,
        allowAuthRefresh: AtomicBoolean,
    ): List<ListedAssignmentLite> {
        while (true) {
            val req = Request.Builder()
                .url("$COLAB_DOMAIN$TUN_ENDPOINT/assignments?authuser=0")
                .get()
                .header("Authorization", "Bearer ${tokenRef.get()}")
                .header("Accept", "application/json")
                .header(AGENT_HEADER, AGENT_VALUE)
                .build()

            try {
                var needsRefreshRetry = false
                val parsed = controlHttpClient.executeCancellable(req).use { resp ->
                    if (resp.code == 401) {
                        if (allowAuthRefresh.compareAndSet(true, false)) {
                            AppLogger.w(TAG, "Colab GET /assignments returned 401 — refreshing OAuth access token...")
                            needsRefreshRetry = true
                            return@use emptyList()
                        } else {
                            failUnauthorized()
                        }
                    }
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = stripXssi(resp.body?.string().orEmpty())
                    if (body.isBlank()) return@use emptyList()
                    val arr = json.parseToJsonElement(body).jsonObject["assignments"]?.jsonArray
                        ?: return@use emptyList()
                    arr.mapNotNull { el ->
                        val o = el.jsonObject
                        val endpoint = o["endpoint"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val acc = o["accelerator"]?.jsonPrimitive?.content ?: "T4"
                        val proxy = o["runtimeProxyInfo"]?.jsonObject ?: return@mapNotNull null
                        val url = proxy["url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val token = proxy["token"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        ListedAssignmentLite(endpoint, acc, url, token)
                    }
                }
                if (needsRefreshRetry) {
                    tokenRef.set(refreshTokenOrFailAuth())
                    continue
                }
                return parsed
            } catch (ce: CancellationException) {
                throw ce
            } catch (auth: ColabAuthRequiredException) {
                throw auth
            } catch (_: Throwable) {
                return emptyList()
            }
        }
    }

    private suspend fun isProxyReachable(
        session: ColabRuntimeSession,
        tries: Int = 1,
    ): Boolean {
        val url = "${session.proxyUrl}/api/kernels?authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
        val maxTries = tries.coerceAtLeast(1)
        for (i in 0 until maxTries) {
            val req = Request.Builder()
                .url(url)
                .get()
                .header(AGENT_HEADER, AGENT_VALUE)
                .header(PROXY_TOKEN_HEADER, session.proxyToken)
                .build()
            val ok = try {
                probeHttpClient.executeCancellable(req).use { it.isSuccessful }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (ok) return true
            if (i + 1 < maxTries) {
                delay(600L * (i + 1))
            }
        }
        return false
    }

    suspend fun unassignActiveRuntime() {
        val session = activeSession ?: return
        activeSession = null
        runCatching { unassign(session.endpoint) }
    }

    suspend fun unassign(endpoint: String) = withContext(Dispatchers.IO) {
        var accessToken = authManager.getValidAccessToken()
        val unassignUrl = "$COLAB_DOMAIN$TUN_ENDPOINT/unassign/$endpoint?authuser=0"
        var refreshedOnce = false
        var xsrf: String? = null
        while (true) {
            val getReq = Request.Builder()
                .url(unassignUrl)
                .get()
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json")
                .header(AGENT_HEADER, AGENT_VALUE)
                .build()
            var retryWithFreshToken = false
            xsrf = abortHttpClient.executeCancellable(getReq).use { resp ->
                if (resp.code == 401 && !refreshedOnce) {
                    refreshedOnce = true
                    retryWithFreshToken = true
                    return@use null
                }
                val body = stripXssi(resp.body?.string().orEmpty())
                if (!resp.isSuccessful) return@withContext
                json.parseToJsonElement(body).jsonObject["token"]?.jsonPrimitive?.content
            }
            if (retryWithFreshToken) {
                accessToken = refreshTokenOrFailAuth()
                continue
            }
            break
        }
        val xsrfToken = xsrf ?: return@withContext

        val postReq = Request.Builder()
            .url(unassignUrl)
            .post(ByteArray(0).toRequestBody(null))
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(XSRF_HEADER, xsrfToken)
            .build()
        abortHttpClient.executeCancellable(postReq).close()
    }

    private fun encodeJupyterPathSegments(cleanPath: String): String =
        cleanPath.trim('/').split('/')
            .filter { it.isNotEmpty() }
            .joinToString("/") { seg -> URLEncoder.encode(seg, "UTF-8").replace("+", "%20") }

    suspend fun ensureDirectory(
        session: ColabRuntimeSession,
        remoteDirPath: String,
    ) = withContext(Dispatchers.IO) {
        val segments = remoteDirPath.trim('/').split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return@withContext
        val prefix = StringBuilder()
        for (seg in segments) {
            if (prefix.isNotEmpty()) prefix.append('/')
            prefix.append(seg)
            val curPath = prefix.toString()
            val encodedPath = encodeJupyterPathSegments(curPath)
            val url = "${session.proxyUrl}/api/contents/$encodedPath?authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
            val payload = buildJsonObject {
                put("type", "directory")
            }.toString()
            val req = Request.Builder()
                .url(url)
                .put(payload.toRequestBody(JSON_MEDIA))
                .header("Accept", "application/json")
                .header(AGENT_HEADER, AGENT_VALUE)
                .header(PROXY_TOKEN_HEADER, session.proxyToken)
                .build()
            runCatching {
                controlHttpClient.executeCancellable(req).use { resp ->
                    if (!resp.isSuccessful && resp.code != 409) {
                        AppLogger.w(TAG, "ensureDirectory($curPath) returned ${resp.code}")
                    }
                }
            }
        }
    }

    private val remoteDirSizeCache = java.util.concurrent.ConcurrentHashMap<String, MutableMap<String, Long>>()

    private fun dirCacheKey(endpoint: String, cleanDirPath: String): String =
        "$endpoint|${cleanDirPath.trim('/')}"

    private fun recordUploadedFileSize(session: ColabRuntimeSession, cleanRemotePath: String, byteSize: Long) {
        if (byteSize <= 0L) return
        val parentDir = extractParentDirForUpload(cleanRemotePath)
        val fileName = cleanRemotePath.substringAfterLast('/')
        val key = dirCacheKey(session.endpoint, parentDir)
        val map = remoteDirSizeCache.computeIfAbsent(key) { java.util.concurrent.ConcurrentHashMap() }
        map[fileName] = byteSize
    }

    private fun removeCachedFileSize(session: ColabRuntimeSession, cleanRemotePath: String) {
        val parentDir = extractParentDirForUpload(cleanRemotePath)
        val fileName = cleanRemotePath.substringAfterLast('/')
        remoteDirSizeCache[dirCacheKey(session.endpoint, parentDir)]?.remove(fileName)
    }

    suspend fun listDirectoryFileSizes(
        session: ColabRuntimeSession,
        remoteDirPath: String,
        forceRefresh: Boolean = false,
    ): Map<String, Long> = withContext(Dispatchers.IO) {
        val cleanDir = remoteDirPath.trim('/')
        val key = dirCacheKey(session.endpoint, cleanDir)
        if (!forceRefresh) {
            remoteDirSizeCache[key]?.let { cached ->
                return@withContext cached
            }
        }
        val encodedDir = encodeJupyterPathSegments(cleanDir)
        val pathPart = if (encodedDir.isEmpty()) "" else "/$encodedDir"
        val url = "${session.proxyUrl}/api/contents$pathPart?content=1&authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(PROXY_TOKEN_HEADER, session.proxyToken)
            .build()
        val parsed = runCatching {
            probeHttpClient.executeCancellable(req).use { resp ->
                if (!resp.isSuccessful) return@use emptyMap()
                val raw = resp.body?.string().orEmpty()
                parseDirectoryFileSizesFromContentsJson(raw)
            }
        }.getOrDefault(emptyMap())
        val map = remoteDirSizeCache.computeIfAbsent(key) { java.util.concurrent.ConcurrentHashMap() }
        map.putAll(parsed)
        parsed
    }

    suspend fun uploadBytes(
        session: ColabRuntimeSession,
        bytes: ByteArray,
        remotePath: String,
    ) = uploadBytesWithClient(httpClient, session, bytes, remotePath)

    private suspend fun uploadBytesWithClient(
        client: OkHttpClient,
        session: ColabRuntimeSession,
        bytes: ByteArray,
        remotePath: String,
    ) = withContext(Dispatchers.IO) {
        val cleanPath = remotePath.trim('/')
        val encodedPath = encodeJupyterPathSegments(cleanPath)
        val url = "${session.proxyUrl}/api/contents/$encodedPath?authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
        val filename = cleanPath.substringAfterLast('/')
        val parentDir = extractParentDirForUpload(cleanPath)
        if (parentDir.isNotBlank()) {
            ensureDirectory(session, parentDir)
        }

        val chunkSize = 4 * 1024 * 1024
        if (bytes.size <= chunkSize) {
            putContentChunk(client, session, url, cleanPath, filename, bytes, chunk = 1)
        } else {
            var offset = 0
            var chunkNum = 1
            while (offset < bytes.size) {
                val end = minOf(offset + chunkSize, bytes.size)
                val slice = bytes.copyOfRange(offset, end)
                val isLast = end >= bytes.size
                putContentChunk(
                    client = client,
                    session = session,
                    url = url,
                    remotePath = cleanPath,
                    filename = filename,
                    slice = slice,
                    chunk = if (isLast) -1 else chunkNum,
                )
                offset = end
                chunkNum++
            }
        }
    }

    suspend fun uploadFile(
        session: ColabRuntimeSession,
        localFile: File,
        remotePath: String,
    ) {
        val cleanPath = remotePath.trim('/')
        val filename = cleanPath.substringAfterLast('/')
        val parentDir = extractParentDirForUpload(cleanPath)
        val localSize = localFile.length()
        if (localSize > 0L) {
            val existing = listDirectoryFileSizes(session, parentDir)
            if (shouldSkipExistingUpload(filename, localSize, existing)) {
                AppLogger.i(TAG, "Skipping upload (already exists on VM with exact size $localSize bytes): $cleanPath")
                return
            }
        }
        uploadBytes(session, localFile.readBytes(), remotePath)
        recordUploadedFileSize(session, cleanPath, localSize)
    }

    suspend fun uploadText(
        session: ColabRuntimeSession,
        text: String,
        remotePath: String,
    ) = uploadBytes(session, text.toByteArray(Charsets.UTF_8), remotePath)

    private suspend fun putContentChunk(
        client: OkHttpClient,
        session: ColabRuntimeSession,
        url: String,
        remotePath: String,
        filename: String,
        slice: ByteArray,
        chunk: Int,
    ) {
        val b64 = Base64.encodeToString(slice, Base64.NO_WRAP)
        val payload = buildJsonObject {
            put("name", filename)
            put("path", remotePath)
            put("type", "file")
            put("format", "base64")
            put("content", b64)
            put("chunk", chunk)
        }.toString()

        val req = Request.Builder()
            .url(url)
            .put(payload.toRequestBody(JSON_MEDIA))
            .header("Accept", "application/json")
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(PROXY_TOKEN_HEADER, session.proxyToken)
            .build()

        val resp = try {
            client.executeCancellable(req)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ioe: IOException) {
            if (activeSession?.endpoint == session.endpoint || activeSession?.proxyUrl == session.proxyUrl) {
                activeSession = null
            }
            throw ColabConnectionLostException("Colab file upload connection lost ($remotePath): ${ioe.message}", ioe)
        }

        resp.use { r ->
            if (!r.isSuccessful) {
                val bodyPreview = r.body?.string().orEmpty().take(300)
                if (r.code == 404 || r.code == 410 || r.code == 502 || r.code == 503 || r.code == 504) {
                    if (activeSession?.endpoint == session.endpoint || activeSession?.proxyUrl == session.proxyUrl) {
                        activeSession = null
                    }
                    throw ColabConnectionLostException(
                        "Colab file upload proxy unavailable ($remotePath, ${r.code}): $bodyPreview",
                    )
                }
                throw IllegalStateException("Colab file upload failed ($remotePath, ${r.code}): $bodyPreview")
            }
        }
    }

    suspend fun downloadRemoteFile(
        session: ColabRuntimeSession,
        remotePath: String,
        destFile: File,
        onProgress: ((Int) -> Unit)? = null,
    ): File = withContext(Dispatchers.IO) {
        val cleanPath = remotePath.trim('/')
        val encodedPath = encodeJupyterPathSegments(cleanPath)
        destFile.parentFile?.mkdirs()
        if (destFile.exists()) destFile.delete()

        val filesUrl = "${session.proxyUrl}/files/$encodedPath?authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
        val filesReq = Request.Builder()
            .url(filesUrl)
            .get()
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(PROXY_TOKEN_HEADER, session.proxyToken)
            .build()

        val directOk = runCatching {
            mediaHttpClient.executeCancellable(filesReq).use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body ?: return@use false
                val totalBytes = body.contentLength()
                var downloaded = 0L
                var lastReportedPct = -1
                body.byteStream().use { input ->
                    destFile.outputStream().use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n > 0) {
                                output.write(buf, 0, n)
                                downloaded += n
                                if (totalBytes > 0L && onProgress != null) {
                                    val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                    if (pct != lastReportedPct) {
                                        lastReportedPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }
                }
                destFile.exists() && destFile.length() > 0L
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            AppLogger.w(TAG, "Direct /files download failed for $remotePath (${err.message}); trying /api/contents...")
        }.getOrDefault(false)

        if (directOk) {
            onProgress?.invoke(100)
            return@withContext destFile
        }

        if (destFile.exists()) destFile.delete()
        val contentsUrl = "${session.proxyUrl}/api/contents/$encodedPath?type=file&format=base64&content=1&authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
        val contentsReq = Request.Builder()
            .url(contentsUrl)
            .get()
            .header("Accept", "application/json")
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(PROXY_TOKEN_HEADER, session.proxyToken)
            .build()

        mediaHttpClient.executeCancellable(contentsReq).use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Colab file download failed ($remotePath, ${resp.code}): ${raw.take(400)}")
            }
            val b64 = json.parseToJsonElement(raw).jsonObject["content"]?.jsonPrimitive?.content
                ?: throw IllegalStateException("Colab file download missing content for $remotePath")
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            destFile.writeBytes(bytes)
        }
        if (!destFile.exists() || destFile.length() == 0L) {
            throw IllegalStateException("Downloaded Colab file was empty: $remotePath")
        }
        onProgress?.invoke(100)
        destFile
    }

    suspend fun deleteRemoteFile(
        session: ColabRuntimeSession,
        remotePath: String,
    ) = withContext(Dispatchers.IO) {
        val cleanPath = remotePath.trim('/')
        val encodedPath = encodeJupyterPathSegments(cleanPath)
        val url = "${session.proxyUrl}/api/contents/$encodedPath?authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
        val req = Request.Builder()
            .url(url)
            .delete()
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(PROXY_TOKEN_HEADER, session.proxyToken)
            .build()
        runCatching { controlHttpClient.executeCancellable(req).close() }
        removeCachedFileSize(session, cleanPath)
    }

    suspend fun ensureKernel(session: ColabRuntimeSession): String = withContext(Dispatchers.IO) {
        session.kernelId?.let { existingId ->
            val checkUrl = "${session.proxyUrl}/api/kernels/$existingId?authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
            val checkReq = Request.Builder()
                .url(checkUrl)
                .get()
                .header(AGENT_HEADER, AGENT_VALUE)
                .header(PROXY_TOKEN_HEADER, session.proxyToken)
                .build()
            val alive = try {
                probeHttpClient.executeCancellable(checkReq).use { it.isSuccessful }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (alive) return@withContext existingId
        }

        val createUrl = "${session.proxyUrl}/api/kernels?authuser=0&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"
        val req = Request.Builder()
            .url(createUrl)
            .post("{}".toRequestBody(JSON_MEDIA))
            .header("Accept", "application/json")
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(PROXY_TOKEN_HEADER, session.proxyToken)
            .build()

        val kernelId = try {
            controlHttpClient.executeCancellable(req).use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ColabConnectionLostException("Failed to start Jupyter kernel (${resp.code}): $raw")
                }
                json.parseToJsonElement(raw).jsonObject["id"]?.jsonPrimitive?.content
                    ?: throw ColabConnectionLostException("Missing kernel id in response: $raw")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: ColabConnectionLostException) {
            throw e
        } catch (io: IOException) {
            throw ColabConnectionLostException("Kernel creation failed: ${io.message}", io)
        }
        session.kernelId = kernelId
        if (session.sessionId == null) {
            session.sessionId = UUID.randomUUID().toString()
        }
        kernelId
    }

    suspend fun executeWorkerWithAutoRecover(
        workerScript: String,
        envVars: Map<String, String>,
        initialSession: ColabRuntimeSession? = null,
        onStatus: (String) -> Unit,
        onBeforeExecute: (suspend (ColabRuntimeSession) -> Unit)? = null,
        onOutputLine: (String) -> Unit,
    ) {
        validateWorkerEnvForExecution(envVars)
        val session = if (initialSession != null) {
            if (activeSession == null) activeSession = initialSession
            initialSession
        } else {
            ensureWarmT4Runtime(onStatus)
        }

        try {
            currentCoroutineContext().ensureActive()
            onBeforeExecute?.invoke(session)
            currentCoroutineContext().ensureActive()
            executeOnRuntime(session, workerScript, envVars, onOutputLine)
            return
        } catch (ce: CancellationException) {
            throw ce
        } catch (auth: ColabAuthRequiredException) {
            throw auth
        } catch (fatal: ColabFatalKernelCrashException) {
            AppLogger.e(TAG, "Fatal Colab kernel crash — aborting without allocating a 2nd T4 GPU: ${fatal.message}")
            throw fatal
        } catch (firstErr: Throwable) {
            if (!shouldRetryOnSameVm(firstErr)) {
                AppLogger.e(TAG, "Non-retryable Colab worker failure — aborting without allocating a 2nd T4 GPU: ${firstErr.message}")
                throw firstErr
            }
            AppLogger.w(TAG, "Transient Colab connection issue on attempt 1 — retrying once on SAME VM without re-uploading existing files", firstErr)
            onStatus("Connection interrupted — checking the same Colab T4 VM (existing uploads will be skipped)…")
            if (!waitForRuntimeReady(session, timeoutMs = 25_000L)) {
                throw firstErr
            }
            try {
                currentCoroutineContext().ensureActive()
                onBeforeExecute?.invoke(session)
                currentCoroutineContext().ensureActive()
                executeOnRuntime(session, workerScript, envVars, onOutputLine)
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (auth: ColabAuthRequiredException) {
                throw auth
            } catch (retryErr: Throwable) {
                AppLogger.e(TAG, "Same-VM retry failed — stopping cleanly without allocating a 2nd T4 GPU", retryErr)
                throw retryErr
            }
        }
    }

    private suspend fun executeOnRuntime(
        session: ColabRuntimeSession,
        workerScript: String,
        envVars: Map<String, String>,
        onOutputLine: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        validateWorkerEnvForExecution(envVars)
        val kernelId = ensureKernel(session)
        val jupyterSessionId = session.sessionId ?: UUID.randomUUID().toString().also { session.sessionId = it }

        val wsSchemeUrl = session.proxyUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val wsUrl = "$wsSchemeUrl/api/kernels/$kernelId/channels" +
            "?session_id=${urlEncode(jupyterSessionId)}" +
            "&colab-runtime-proxy-token=${urlEncode(session.proxyToken)}"

        val prelude = buildPythonPrelude(envVars)
        val fullCode = prelude + "\n" + workerScript
        val msgId = UUID.randomUUID().toString().replace("-", "")

        val executeMsg = buildJsonObject {
            put("header", buildJsonObject {
                put("msg_id", msgId)
                put("session", jupyterSessionId)
                put("username", "subcolab")
                put("date", Instant.now().toString())
                put("msg_type", "execute_request")
                put("version", "5.3")
            })
            put("parent_header", buildJsonObject {})
            put("metadata", buildJsonObject {})
            put("content", buildJsonObject {
                put("code", fullCode)
                put("silent", false)
                put("store_history", false)
                put("user_expressions", buildJsonObject {})
                put("allow_stdin", false)
                put("stop_on_error", true)
            })
            put("buffers", buildJsonArray {})
            put("channel", "shell")
        }.toString()

        val done = CompletableDeferred<Unit>()
        val isCancelled = AtomicBoolean(false)
        val lineBuffer = StringBuilder()
        val outputTail = OutputTailBuffer(DEFAULT_FAILURE_TAIL_LINES)

        fun flushBuffer(forceRemaining: Boolean = false) {
            if (isCancelled.get()) return
            while (true) {
                if (isCancelled.get()) return
                val nl = lineBuffer.indexOf("\n")
                if (nl < 0) break
                val line = lineBuffer.substring(0, nl)
                lineBuffer.delete(0, nl + 1)
                outputTail.addLine(line)
                onOutputLine(line)
            }
            if (forceRemaining && !isCancelled.get() && lineBuffer.isNotEmpty()) {
                val tailLine = lineBuffer.toString()
                outputTail.addLine(tailLine)
                onOutputLine(tailLine)
                lineBuffer.clear()
            }
        }

        val wsReq = Request.Builder()
            .url(wsUrl)
            .header(AGENT_HEADER, AGENT_VALUE)
            .header(PROXY_TOKEN_HEADER, session.proxyToken)
            .build()

        val ws = wsHttpClient.newWebSocket(
            wsReq,
            object : WebSocketListener() {
                private var sawIdle = false
                private var executionError: String? = null
                private var executionTraceback: List<String> = emptyList()

                private fun parseTracebackLines(content: JsonObject): List<String> {
                    val arr = content["traceback"]?.jsonArray ?: return emptyList()
                    return arr.mapNotNull { el ->
                        runCatching { el.jsonPrimitive.content }.getOrNull()
                    }
                }

                private fun buildDetailedFailure(): String {
                    val err = executionError ?: "Colab worker failed"
                    return formatExecutionFailureMessage(
                        errorSummary = err,
                        tracebackLines = executionTraceback,
                        outputTailLines = outputTail.snapshot(),
                    )
                }

                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (isCancelled.get() || done.isCompleted) {
                        webSocket.cancel()
                        return
                    }
                    AppLogger.i(TAG, "Jupyter WebSocket opened (kernel=$kernelId)")
                    webSocket.send(executeMsg)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (isCancelled.get() || done.isCompleted) return
                    runCatching {
                        val root = json.parseToJsonElement(text).jsonObject
                        val parentMsgId = root["parent_header"]?.jsonObject
                            ?.get("msg_id")?.jsonPrimitive?.content
                        val headerType = root["header"]?.jsonObject
                            ?.get("msg_type")?.jsonPrimitive?.content
                        val content = root["content"]?.jsonObject

                        if (headerType == "status") {
                            val state = content?.get("execution_state")?.jsonPrimitive?.content
                            if ((state == "dead" || state == "restarting") && !done.isCompleted) {
                                flushBuffer(forceRemaining = true)
                                val detailed = formatExecutionFailureMessage(
                                    errorSummary = "Kernel crash: kernel entered $state state (likely OOM-kill SIGKILL or native SIGSEGV)",
                                    tracebackLines = executionTraceback,
                                    outputTailLines = outputTail.snapshot(),
                                )
                                AppLogger.e(TAG, "Jupyter kernel entered $state state (fatal — will not allocate a 2nd T4):\n$detailed")
                                done.completeExceptionally(ColabFatalKernelCrashException(detailed))
                                return
                            }
                            if (parentMsgId == msgId && state == "idle") {
                                sawIdle = true
                                flushBuffer(forceRemaining = true)
                                if (!done.isCompleted) {
                                    if (executionError != null) {
                                        val detailed = buildDetailedFailure()
                                        AppLogger.e(TAG, "Jupyter execution failed:\n$detailed")
                                        done.completeExceptionally(RuntimeException(detailed))
                                    } else {
                                        done.complete(Unit)
                                    }
                                }
                            }
                        }

                        if (parentMsgId != msgId || content == null || isCancelled.get()) return@runCatching

                        when (headerType) {
                            "stream" -> {
                                val chunk = content["text"]?.jsonPrimitive?.content.orEmpty()
                                lineBuffer.append(chunk)
                                flushBuffer(forceRemaining = false)
                            }
                            "error" -> {
                                val ename = content["ename"]?.jsonPrimitive?.content ?: "Error"
                                val evalue = content["evalue"]?.jsonPrimitive?.content ?: "Worker failed"
                                executionError = "$ename: $evalue"
                                val tb = parseTracebackLines(content)
                                if (tb.isNotEmpty()) executionTraceback = tb
                                AppLogger.e(TAG, "Jupyter execution error: $executionError")
                            }
                            "execute_reply" -> {
                                val status = content["status"]?.jsonPrimitive?.content
                                if (status == "error") {
                                    if (executionError == null) {
                                        val ename = content["ename"]?.jsonPrimitive?.content
                                        val evalue = content["evalue"]?.jsonPrimitive?.content ?: "Execution error"
                                        executionError = if (!ename.isNullOrBlank()) "$ename: $evalue" else evalue
                                    }
                                    val tb = parseTracebackLines(content)
                                    if (tb.isNotEmpty() && executionTraceback.isEmpty()) executionTraceback = tb
                                    AppLogger.e(TAG, "Jupyter execute_reply error: $executionError")
                                }
                                if (sawIdle && !done.isCompleted) {
                                    flushBuffer(forceRemaining = true)
                                    if (executionError != null) {
                                        val detailed = buildDetailedFailure()
                                        AppLogger.e(TAG, "Jupyter execute_reply failed:\n$detailed")
                                        done.completeExceptionally(RuntimeException(detailed))
                                    } else {
                                        done.complete(Unit)
                                    }
                                }
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (isCancelled.get() || done.isCompleted) {
                        AppLogger.d(TAG, "Jupyter WebSocket closed after completion (${t::class.simpleName})")
                        return
                    }
                    AppLogger.e(TAG, "Jupyter WebSocket failure: ${response?.code} ${response?.message}", t)
                    done.completeExceptionally(
                        ColabConnectionLostException(
                            "Connection was lost: ${t.message ?: response?.message ?: "WebSocket failure"}",
                            t,
                        ),
                    )
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    AppLogger.i(TAG, "Jupyter WebSocket closed ($code $reason, sawIdle=$sawIdle)")
                    if (!isCancelled.get() && !done.isCompleted) {
                        if (sawIdle) {
                            flushBuffer(forceRemaining = true)
                            done.complete(Unit)
                        } else {
                            done.completeExceptionally(
                                ColabConnectionLostException("Connection was lost (WebSocket closed: $code $reason)"),
                            )
                        }
                    }
                }
            },
        )

        val jobCancelReg = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                isCancelled.set(true)
                runCatching { ws.cancel() }
                done.cancel(cause as? CancellationException)
            }
        }

        try {
            currentCoroutineContext().ensureActive()
            done.await()
        } catch (ce: CancellationException) {
            isCancelled.set(true)
            runCatching { ws.cancel() }
            throw ce
        } finally {
            jobCancelReg?.dispose()
            if (isCancelled.get()) {
                runCatching { ws.cancel() }
            } else {
                runCatching { ws.close(1000, "done") }
            }
        }
    }

    suspend fun executeViaCustomTunnel(
        tunnelBaseUrl: String,
        tunnelToken: String,
        workerScript: String,
        envVars: Map<String, String>,
        onOutputLine: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        validateWorkerEnvForExecution(envVars)
        val base = tunnelBaseUrl.trimEnd('/')
        val payload = buildJsonObject {
            put("script", workerScript)
            put("env", buildJsonObject {
                envVars.forEach { (k, v) -> put(k, v) }
            })
        }.toString()

        val reqBuilder = Request.Builder()
            .url("$base/run")
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("Accept", "text/event-stream")
        if (tunnelToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $tunnelToken")
        }

        wsHttpClient.executeCancellable(reqBuilder.build()).use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Custom tunnel /run failed (${resp.code}): ${resp.body?.string()}")
            }
            val source = resp.body?.source() ?: return@use
            while (!source.exhausted()) {
                currentCoroutineContext().ensureActive()
                val rawLine = source.readUtf8Line() ?: break
                val line = if (rawLine.startsWith("data:")) rawLine.removePrefix("data:").trimStart() else rawLine
                if (line.isNotEmpty()) onOutputLine(line)
            }
        }
    }

    suspend fun sendSeekSignal(
        targetSec: Double,
        useCustomTunnel: Boolean,
        customTunnelUrl: String,
        customTunnelToken: String,
    ) {
        val token = UUID.randomUUID().toString().take(8)
        val payload = "$token:${"%.2f".format(java.util.Locale.US, targetSec)}"
        if (useCustomTunnel && customTunnelUrl.isNotBlank()) {
            withContext(Dispatchers.IO) {
                val body = buildJsonObject { put("seek", payload) }.toString()
                val req = Request.Builder()
                    .url("${customTunnelUrl.trimEnd('/')}/seek")
                    .post(body.toRequestBody(JSON_MEDIA))
                    .apply { if (customTunnelToken.isNotBlank()) header("Authorization", "Bearer $customTunnelToken") }
                    .build()
                runCatching { controlHttpClient.executeCancellable(req).close() }
            }
            return
        }
        val session = activeSession ?: return
        runCatching {
            uploadBytesWithClient(
                client = controlHttpClient,
                session = session,
                bytes = payload.toByteArray(Charsets.UTF_8),
                remotePath = "/content/subcolab_seek.txt",
            )
        }
    }

    suspend fun sendAbortSignal(
        useCustomTunnel: Boolean,
        customTunnelUrl: String,
        customTunnelToken: String,
    ) {
        if (useCustomTunnel && customTunnelUrl.isNotBlank()) {
            withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("${customTunnelUrl.trimEnd('/')}/abort")
                    .post("{}".toRequestBody(JSON_MEDIA))
                    .apply { if (customTunnelToken.isNotBlank()) header("Authorization", "Bearer $customTunnelToken") }
                    .build()
                runCatching { abortHttpClient.executeCancellable(req).close() }
            }
            return
        }
        val session = activeSession ?: return
        runCatching {
            uploadBytesWithClient(
                client = abortHttpClient,
                session = session,
                bytes = "1\n".toByteArray(Charsets.UTF_8),
                remotePath = "/content/subcolab_abort",
            )
        }
    }

    suspend fun clearColabModelCaches(
        onStatus: (String) -> Unit = {},
    ): Result<String> = withContext(Dispatchers.IO) {
        val session = activeSession
            ?: return@withContext Result.success("Colab T4 is not currently connected — no active VRAM/disk models to clear.")
        onStatus("Clearing loaded VRAM/RAM models & Colab disk cache...")
        val script = """
            import gc, os, shutil
            _cleared_mem = 0
            _store = globals().get('_SUBCOLAB_MODEL_CACHE')
            if isinstance(_store, dict):
                _cleared_mem = len(_store)
                _store.clear()
            gc.collect()
            try:
                import torch
                if torch.cuda.is_available():
                    torch.cuda.empty_cache()
                    torch.cuda.ipc_collect()
            except Exception:
                pass
            _paths = [
                '/content/whisper_models',
                os.path.expanduser('~/.cache/huggingface/hub'),
                os.path.expanduser('~/.cache/huggingface/xet'),
                os.path.expanduser('~/.cache/torch/hub'),
                os.path.expanduser('~/.cache/nemo'),
            ]
            _freed_bytes = 0
            for _p in _paths:
                if os.path.isdir(_p):
                    for _root, _, _files in os.walk(_p):
                        for _f in _files:
                            try:
                                _freed_bytes += os.path.getsize(os.path.join(_root, _f))
                            except OSError:
                                pass
                    shutil.rmtree(_p, ignore_errors=True)
            print(f'@@SUBCOLAB_CACHE_CLEARED@@ {_cleared_mem} {_freed_bytes / (1024.0 * 1024.0):.1f}', flush=True)
        """.trimIndent()
        var summary = "Cleared loaded Colab models and disk cache."
        return@withContext runCatching {
            executeOnRuntime(
                session = session,
                workerScript = script,
                envVars = emptyMap(),
                onOutputLine = { line ->
                    if (line.startsWith("@@SUBCOLAB_CACHE_CLEARED@@")) {
                        val parts = line.removePrefix("@@SUBCOLAB_CACHE_CLEARED@@").trim().split(" ")
                        val memCount = parts.getOrNull(0)?.toIntOrNull() ?: 0
                        val mbFreed = parts.getOrNull(1) ?: "0.0"
                        summary = "Cleared $memCount warm model(s) from memory & freed $mbFreed MB of Colab disk cache."
                    }
                },
            )
            AppLogger.i(TAG, summary)
            summary
        }
    }

    suspend fun upgradeColabRuntimePackages(
        onStatus: (String) -> Unit = {},
    ): Result<String> = withContext(Dispatchers.IO) {
        val session = activeSession
            ?: return@withContext Result.success("Colab runtime not active — latest ML packages will install automatically on next run.")
        onStatus("Updating Colab ML libraries (faster-whisper, transformers, hf_transfer, yt-dlp)...")
        val script = """
            import importlib, os, shutil, subprocess, sys
            _pkgs = ['faster-whisper', 'ctranslate2', 'transformers', 'huggingface_hub', 'hf_transfer', 'accelerate', 'yt-dlp']
            _uv = shutil.which('uv')
            if _uv:
                _cmd = [_uv, 'pip', 'install', '--system', '-q', '--upgrade'] + _pkgs
            else:
                _cmd = [sys.executable, '-m', 'pip', 'install', '-q', '--upgrade'] + _pkgs
            _res = subprocess.run(_cmd, capture_output=True, text=True)
            _store = globals().get('_SUBCOLAB_MODEL_CACHE')
            if isinstance(_store, dict):
                _store.clear()
            importlib.invalidate_caches()
            print(f'@@SUBCOLAB_UPGRADE_DONE@@ {_res.returncode}', flush=True)
        """.trimIndent()
        var exitCode = 0
        return@withContext runCatching {
            executeOnRuntime(
                session = session,
                workerScript = script,
                envVars = emptyMap(),
                onOutputLine = { line ->
                    if (line.startsWith("@@SUBCOLAB_UPGRADE_DONE@@")) {
                        exitCode = line.removePrefix("@@SUBCOLAB_UPGRADE_DONE@@").trim().toIntOrNull() ?: 0
                    }
                },
            )
            if (exitCode == 0) {
                "Updated Colab ML packages (faster-whisper, transformers, hf_transfer, yt-dlp)."
            } else {
                "Colab package update completed with partial warnings (code $exitCode)."
            }
        }
    }

    private fun buildPythonPrelude(envVars: Map<String, String>): String {
        val sb = StringBuilder()
        sb.append("import os, sys, warnings\n")
        sb.append("os.environ['USE_TF'] = '0'\n")
        sb.append("os.environ['USE_FLAX'] = '0'\n")
        sb.append("os.environ['USE_JAX'] = '0'\n")
        sb.append("os.environ['USE_TORCH'] = '1'\n")
        sb.append("os.environ['TRANSFORMERS_NO_TF'] = '1'\n")
        sb.append("os.environ['TRANSFORMERS_NO_FLAX'] = '1'\n")
        sb.append("os.environ['HF_HUB_ENABLE_HF_TRANSFER'] = '1'\n")
        sb.append("os.environ['HF_HUB_ENABLE_HF_XET'] = '1'\n")
        sb.append("os.environ['HF_HUB_DOWNLOAD_TIMEOUT'] = '60'\n")
        sb.append("os.environ.setdefault('HF_HUB_DISABLE_TELEMETRY', '1')\n")
        sb.append("os.environ.setdefault('HF_HUB_DISABLE_IMPLICIT_TOKEN', '1')\n")
        sb.append("sys.argv = ['colab_worker.py']\n")
        sb.append("__name__ = '__main__'\n")
        sb.append("warnings.filterwarnings('ignore', message='To exit: use')\n")
        sb.append("for _sc_k in [k for k in list(os.environ.keys()) if k.startswith('SUBCOLAB_')]:\n")
        sb.append("    os.environ.pop(_sc_k, None)\n")
        envVars.forEach { (k, v) ->
            val escapedKey = k.replace("\\", "\\\\").replace("'", "\\'")
            val escapedVal = v.replace("\\", "\\\\").replace("'", "\\'")
            sb.append("os.environ['$escapedKey'] = '$escapedVal'\n")
        }
        return sb.toString()
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
