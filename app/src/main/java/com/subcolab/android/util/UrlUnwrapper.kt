package com.subcolab.android.util

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object UrlUnwrapper {

    private val URL_REGEX = Regex("""https?://[^\s<>"'\)\]]+""")
    private val SHORTS_REGEX = Regex("""youtube\.com/shorts/([A-Za-z0-9_-]{6,})""")
    private val LIVE_REGEX = Regex("""youtube\.com/live/([A-Za-z0-9_-]{6,})""")

    /**
     * Extracts the first HTTP(S) URL from arbitrary shared text (e.g. YouTube Share sheet text)
     * and unwraps redirect wrappers (`google.com/goto?url=...`, `l.instagram.com`, etc.)
     * as well as normalizing `youtube.com/shorts/...` and `youtube.com/live/...` links.
     */
    fun extractAndUnwrap(rawInput: String?): String {
        if (rawInput.isNullOrBlank()) return ""
        val trimmed = rawInput.trim()
        val extracted = URL_REGEX.find(trimmed)?.value ?: trimmed
        return unwrap(extracted)
    }

    fun unwrap(rawUrl: String): String {
        var current = rawUrl.trim()
        if (current.isEmpty()) return ""

        // Unwrap nested redirect URLs up to 3 hops
        repeat(3) {
            val unwrapped = unwrapSingleHop(current) ?: return@repeat
            if (unwrapped == current) return@repeat
            current = unwrapped
        }

        // Normalize YouTube Shorts -> standard watch?v=... URL
        SHORTS_REGEX.find(current)?.let { match ->
            val id = match.groupValues[1]
            return "https://www.youtube.com/watch?v=$id"
        }

        // Normalize YouTube Live URLs -> standard watch?v=... URL
        LIVE_REGEX.find(current)?.let { match ->
            val id = match.groupValues[1]
            return "https://www.youtube.com/watch?v=$id"
        }

        // Normalize share.echomusic.fun links cleanly (preserve path/query for extractor or unwrap wrapper params)
        normalizeEchoMusicShareUrl(current)?.let { normalized ->
            current = normalized
        }

        return current
    }

    /**
     * Normalizes `share.echomusic.fun` share URLs into a direct target URL when query params
     * carry a YouTube/YT Music target (`url`/`u`/`q`/`v`/`id`/`list`), or strips tracking params.
     */
    fun normalizeEchoMusicShareUrl(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "share.echomusic.fun" && !host.endsWith(".echomusic.fun")) return null

        val params = parseQueryParams(uri.rawQuery)
        val embedded = params["url"] ?: params["u"] ?: params["q"] ?: params["target"]
        if (!embedded.isNullOrBlank() && (embedded.startsWith("http://") || embedded.startsWith("https://"))) {
            return embedded
        }
        val videoId = params["v"] ?: params["video"] ?: params["videoId"]
        if (!videoId.isNullOrBlank() && videoId.matches(Regex("[A-Za-z0-9_-]{6,}"))) {
            return "https://www.youtube.com/watch?v=$videoId"
        }
        val listId = params["list"] ?: params["playlist"]
        if (!listId.isNullOrBlank() && listId.matches(Regex("[A-Za-z0-9_-]{2,}"))) {
            return "https://www.youtube.com/playlist?list=$listId"
        }
        val path = uri.path.orEmpty().trim('/')
        // Common EchoMusic share path patterns: /track/<id>, /video/<id>, /playlist/<id>
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size >= 2) {
            val kind = segments[0].lowercase()
            val id = segments[1]
            if ((kind == "track" || kind == "song" || kind == "video" || kind == "watch") &&
                id.matches(Regex("[A-Za-z0-9_-]{11}"))
            ) {
                return "https://music.youtube.com/watch?v=$id"
            }
            if ((kind == "playlist" || kind == "album") && id.matches(Regex("[A-Za-z0-9_-]{10,}"))) {
                return "https://music.youtube.com/playlist?list=$id"
            }
        }
        return "https://$host${uri.rawPath ?: ""}".let { base ->
            val kept = params.filterKeys { k ->
                !k.lowercase().startsWith("utm_") && k != "si" && k != "fbclid" && k != "gclid"
            }
            if (kept.isEmpty()) base else "$base?${kept.entries.joinToString("&") { "${it.key}=${it.value}" }}"
        }
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else pair.substring(0, idx) to runCatching {
                URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
            }.getOrDefault(pair.substring(idx + 1))
        }.toMap()
    }

    private fun unwrapSingleHop(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path?.lowercase() ?: ""

        val isRedirectWrapper =
            (host.contains("google.") && (path.startsWith("/goto") || path.startsWith("/url"))) ||
                host == "l.instagram.com" ||
                host == "l.facebook.com" ||
                host == "lm.facebook.com" ||
                (host == "www.youtube.com" && path == "/redirect")

        if (!isRedirectWrapper) return null

        val params = parseQueryParams(uri.rawQuery)

        val target = params["url"] ?: params["q"] ?: params["u"]
        return target?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    fun isValidVideoUrl(url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return !uri.host.isNullOrBlank()
    }

    /**
     * Detects explicit playlist/album/set URLs (e.g. YouTube/YT Music `/playlist?list=...`,
     * `/browse/VL...`, SoundCloud `/sets/...`, Bandcamp `/album/...`, Vimeo `/showcase/...`).
     * Intentionally ignores `/watch?v=...&list=RD...` radio mix URLs so single-track shares stay fast.
     */
    fun isExplicitPlaylistUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path?.lowercase().orEmpty()
        val query = uri.rawQuery?.lowercase().orEmpty()

        if ((host.contains("youtube.com") || host.contains("youtu.be"))) {
            val listId = query.split("&")
                .firstOrNull { it.startsWith("list=") }
                ?.substringAfter("list=")
                .orEmpty()
            if (listId.startsWith("rd")) return false
            if (path.startsWith("/playlist") && listId.isNotBlank()) return true
            if (host.startsWith("music.youtube.") && path.startsWith("/browse/vl") && !path.startsWith("/browse/vlrd")) return true
            return false
        }
        if (host.contains("soundcloud.com") && path.contains("/sets/")) return true
        if (host.contains("bandcamp.com") && path.contains("/album/")) return true
        if (host.contains("vimeo.com") && path.contains("/showcase/")) return true
        if (host.contains("bilibili.com") && (path.contains("/lists/") || path.contains("/medialist/"))) return true
        return false
    }
}
