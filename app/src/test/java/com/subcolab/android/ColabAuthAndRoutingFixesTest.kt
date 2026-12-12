package com.subcolab.android

import com.subcolab.android.colab.COLAB_AUTH_REQUIRED_MESSAGE
import com.subcolab.android.colab.ColabAuthRequiredException
import com.subcolab.android.colab.ColabClient
import com.subcolab.android.colab.ColabTokenProvider
import com.subcolab.android.gemini.GeminiClient
import com.subcolab.android.gemini.SubtitleEngineRouter
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.JobProgressState
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.SettingsTarget
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ColabAuthAndRoutingFixesTest {

    private class FakeColabTokenProvider(
        private var token: String = "stale-token",
        private val refreshedToken: String = "fresh-token",
    ) : ColabTokenProvider {
        var refreshCalls = 0
        var expiredCalls = 0
        var signedIn = true

        override fun isSignedIn(): Boolean = signedIn

        override suspend fun getValidAccessToken(): String {
            if (!signedIn) throw ColabAuthRequiredException()
            return token
        }

        override suspend fun forceRefreshAccessToken(): String {
            refreshCalls++
            token = refreshedToken
            return refreshedToken
        }

        override fun markSessionExpired(reason: String) {
            expiredCalls++
            signedIn = false
        }
    }

    private fun html401Response(request: okhttp3.Request): Response {
        val html = """<!DOCTYPE html><html lang=en><title>Error 401 (Unauthorized)</title><body><p>Unauthorized</body></html>"""
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .body(html.toResponseBody("text/html".toMediaType()))
            .build()
    }

    private fun jsonOkResponse(request: okhttp3.Request, bodyText: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(bodyText.toResponseBody("application/json".toMediaType()))
            .build()
    }

    @Test
    fun `ColabClient silently refreshes expired token on 401 and retries once cleanly`() = runTest {
        val fakeAuth = FakeColabTokenProvider(token = "expired-1", refreshedToken = "fresh-2")
        val seenAssignAuthHeaders = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path.contains("/assignments") -> {
                        val authHeader = req.header("Authorization").orEmpty()
                        seenAssignAuthHeaders += authHeader
                        if (authHeader == "Bearer fresh-2") {
                            jsonOkResponse(
                                req,
                                ")]}'\n{\"assignments\":[{\"endpoint\":\"ep-1\",\"accelerator\":\"T4\",\"runtimeProxyInfo\":{\"url\":\"https://mock-proxy.local\",\"token\":\"ptok\"}}]}",
                            )
                        } else {
                            html401Response(req)
                        }
                    }
                    path.contains("/api/kernels") -> jsonOkResponse(req, "[]")
                    else -> html401Response(req)
                }
            }
            .build()

        val colabClient = ColabClient(authManager = fakeAuth, httpClient = client)
        val session = colabClient.ensureWarmT4Runtime {}

        assertEquals("ep-1", session.endpoint)
        assertEquals(1, fakeAuth.refreshCalls)
        assertEquals(0, fakeAuth.expiredCalls)
        assertEquals(listOf("Bearer expired-1", "Bearer fresh-2"), seenAssignAuthHeaders)
    }

    @Test
    fun `ColabClient throws friendly ColabAuthRequiredException without HTML when 401 persists after refresh`() = runTest {
        val fakeAuth = FakeColabTokenProvider(token = "bad-1", refreshedToken = "still-bad-2")
        val client = OkHttpClient.Builder()
            .addInterceptor { chain -> html401Response(chain.request()) }
            .build()

        val colabClient = ColabClient(authManager = fakeAuth, httpClient = client)
        var caught: Throwable? = null
        try {
            colabClient.ensureWarmT4Runtime {}
        } catch (t: Throwable) {
            caught = t
        }

        assertTrue(caught is ColabAuthRequiredException)
        assertEquals(COLAB_AUTH_REQUIRED_MESSAGE, caught?.message)
        assertFalse(caught?.message.orEmpty().contains("<html", ignoreCase = true))
        assertEquals(1, fakeAuth.refreshCalls)
        assertTrue(fakeAuth.expiredCalls >= 1)
        assertFalse(fakeAuth.isSignedIn())
    }

    @Test
    fun `allocateFreshT4 never leaks raw 401 HTML and stops retrying after auth failure`() = runTest {
        val fakeAuth = FakeColabTokenProvider(token = "expired", refreshedToken = "still-expired")
        var assignRequestCount = 0
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path.contains("/assignments") -> jsonOkResponse(req, ")]}'\n{\"assignments\":[]}")
                    path.contains("/tun/m/assign") -> {
                        assignRequestCount++
                        html401Response(req)
                    }
                    else -> html401Response(req)
                }
            }
            .build()

        val colabClient = ColabClient(authManager = fakeAuth, httpClient = client)
        var caught: Throwable? = null
        try {
            colabClient.ensureWarmT4Runtime {}
        } catch (t: Throwable) {
            caught = t
        }

        assertTrue(caught is ColabAuthRequiredException)
        assertTrue(ColabClient.isColabAuthError(caught))
        assertFalse(caught?.message.orEmpty().contains("<!DOCTYPE", ignoreCase = true))
        // Should attempt with stale token, refresh once, retry once, then fail fast (2 assign calls max)
        assertEquals(2, assignRequestCount)
    }

    @Test
    fun `sanitizeColabErrorBody and isColabAuthError handle HTML and wrapped exceptions cleanly`() {
        val html401 = "<!DOCTYPE html><html><style>body{color:red}</style><body>Error 401 Unauthorized</body></html>"
        assertEquals(COLAB_AUTH_REQUIRED_MESSAGE, ColabClient.sanitizeColabErrorBody(401, html401))

        val wrapped = RuntimeException("outer", ColabAuthRequiredException())
        assertTrue(ColabClient.isColabAuthError(wrapped))
        assertFalse(ColabClient.isColabAuthError(IOException("timeout")))
    }

    @Test
    fun `WhisperJAV and Large v3 Turbo route to Colab properly without Gemini hijacking`() {
        val whisperJavSettings = AppSettings(
            processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
            transcribeModelId = AiModelCatalog.WHISPER_JAV_ID,
            whisperJavUnlocked = true,
            allowCloudFallbackForLocalModels = true,
        )
        assertFalse(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = whisperJavSettings,
                apiKey = "AIzaFakeKey123",
                durationSec = 180.0,
            ),
        )

        val turboStrictSettings = AppSettings(
            processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB,
            transcribeModelId = AiModelCatalog.TURBO_ASR_ID,
            allowCloudFallbackForLocalModels = false,
        )
        assertFalse(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = turboStrictSettings,
                apiKey = "AIzaFakeKey123",
                durationSec = 180.0,
            ),
        )

        // Explicit GEMINI_ONLY still honors Gemini engine override
        assertTrue(
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = turboStrictSettings.copy(processingEngine = ProcessingEngine.GEMINI_ONLY),
                apiKey = "AIzaFakeKey123",
                durationSec = 180.0,
            ),
        )
    }

    @Test
    fun `GeminiClient extractResponseText reports SAFETY IMAGE_SAFETY OTHER and prompt block reasons`() {
        val imageSafetyJson = """{"candidates":[{"finishReason":"image_safety","content":{"parts":[]}}]}"""
        val (text1, reason1) = GeminiClient.extractResponseText(imageSafetyJson)
        assertEquals("", text1)
        assertEquals("IMAGE_SAFETY", reason1)

        val otherReasonJson = """{"candidates":[{"finishReason":"OTHER","content":{"parts":[]}}]}"""
        val (text2, reason2) = GeminiClient.extractResponseText(otherReasonJson)
        assertEquals("", text2)
        assertEquals("OTHER", reason2)

        val promptBlockedJson = """{"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"}}"""
        val (text3, reason3) = GeminiClient.extractResponseText(promptBlockedJson)
        assertEquals("", text3)
        assertEquals("PROHIBITED_CONTENT", reason3)
    }

    @Test
    fun `SettingsTarget and JobProgressState defaults support Colab auth deep-linking`() {
        assertEquals(SettingsTarget.NONE, SettingsTarget.valueOf("NONE"))
        assertEquals(SettingsTarget.COLAB_AUTH, SettingsTarget.valueOf("COLAB_AUTH"))
        assertFalse(JobProgressState().requiresColabAuth)
    }
}
