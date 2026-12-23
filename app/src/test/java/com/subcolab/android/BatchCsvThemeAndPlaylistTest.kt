package com.subcolab.android

import com.subcolab.android.data.SettingsRepository
import com.subcolab.android.media.BatchListEngine
import com.subcolab.android.media.BatchListItem
import com.subcolab.android.media.BatchOutputMode
import com.subcolab.android.media.BatchSearchCandidate
import com.subcolab.android.media.DownloadErrorDiagnosis
import com.subcolab.android.media.SmartDownloadExecutor
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.LibraryLayoutBackup
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.PlaybackSpeedOptions
import com.subcolab.android.model.UiStyle
import com.subcolab.android.util.UrlUnwrapper
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchCsvThemeAndPlaylistTest {

    // 1. RFC-4180 CSV parsing matching Oldies_export.csv edge cases
    @Test
    fun csvParser_handlesQuotedCommas_escapedQuotes_unicode_shortDirectUrl_fallbackSearch_andDuplicates() {
        val csv = buildString {
            appendLine("Title,Artist,Album,Duration,URL")
            appendLine("""Ain't No Mountain High Enough,"Tammi Terrell, Marvin Gaye",United,2:29,https://share.echomusic.fun/watch?v=dQw4w9WgXcQ""")
            appendLine("""You Make My Dreams,"John Oates, Daryl Hall",Voices,3:10,https://music.youtube.com/watch?v=EErSKhC0CZs""")
            appendLine("\"\"\"Blackmail\"\" Theme\",\"𝐥𝐲𝐫𝐢𝐜𝐬𝟒𝐿𝑖𝑓𝑒\",Singles,0:27,https://www.youtube.com/watch?v=abcDEF12345")
            appendLine("""Duplicate Canonical,"Tammi Terrell, Marvin Gaye",United,2:29,https://youtu.be/dQw4w9WgXcQ""")
            appendLine("""Ain't No Mountain High Enough,"Tammi Terrell, Marvin Gaye",Live,2:35,https://www.youtube.com/watch?v=zzzYYY99999""")
            appendLine("""Missing Url Track,The Temptations,Cloud Nine,3:45,""")
        }

        assertTrue(BatchListEngine.isCsvInput(csv))
        val parsed = BatchListEngine.parseLinesOffline(csv)

        // 5 items: duplicate canonical dQw4w9WgXcQ removed, order preserved
        assertEquals(5, parsed.items.size)
        assertTrue(parsed.ambiguousIndices.isEmpty())

        // Row 1: quoted comma artist + share.echomusic.fun normalized
        val first = parsed.items[0]
        assertTrue(first.isDirectUrl)
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", first.directUrl)
        assertEquals("Tammi Terrell, Marvin Gaye", first.artist)
        assertEquals("United", first.album)
        assertEquals(149, first.durationSec)
        assertNull(first.duplicateWarning)

        // Row 2: quoted comma artist preserved
        val second = parsed.items[1]
        assertTrue(second.isDirectUrl)
        assertEquals("John Oates, Daryl Hall", second.artist)
        assertEquals(190, second.durationSec)

        // Row 3: escaped double quotes + UTF-8 Unicode artist + 27s direct clip kept
        val third = parsed.items[2]
        assertTrue(third.isDirectUrl)
        assertTrue(third.title.contains("\"Blackmail\""))
        assertEquals("𝐥𝐲𝐫𝐢𝐜𝐬𝟒𝐿𝑖𝑓𝑒", third.artist)
        assertEquals(27, third.durationSec)
        val shortDirectScore = BatchListEngine.scoreCandidate(
            item = third,
            cand = BatchSearchCandidate(
                title = third.title,
                uploader = third.artist.orEmpty(),
                url = third.directUrl!!,
                durationSec = 27,
                source = "YT Music",
                isDirectMediaUrl = true,
            ),
            outputMode = BatchOutputMode.AUDIO,
        )
        assertTrue("Expected short 27s direct URL not to be trailer-rejected, got $shortDirectScore", shortDirectScore >= 0)

        // Row 4: different video ID with identical title + artist flagged with warning
        val fourth = parsed.items[3]
        assertTrue(fourth.isDirectUrl)
        assertEquals("yt:zzzYYY99999", fourth.canonicalUrlKey)
        assertNotNull(fourth.duplicateWarning)

        // Row 5: blank URL falls back cleanly to "$title $artist" search
        val fifth = parsed.items[4]
        assertFalse(fifth.isDirectUrl)
        assertNull(fifth.directUrl)
        assertEquals("Missing Url Track The Temptations", fifth.query)
        assertEquals("The Temptations", fifth.artist)
        assertEquals(225, fifth.durationSec)
    }

    @Test
    fun csvParser_handlesReorderedHeaderColumnsCaseInsensitively() {
        val csv = """
            url,DURATION,artist,Title
            https://music.youtube.com/watch?v=12345678901,185,Stevie Wonder,Superstition
        """.trimIndent()
        val parsed = BatchListEngine.parseLinesOffline(csv)
        assertEquals(1, parsed.items.size)
        val item = parsed.items.first()
        assertTrue(item.isDirectUrl)
        assertEquals("Stevie Wonder", item.artist)
        assertEquals(185, item.durationSec)
        assertTrue(item.title.contains("Superstition"))
    }

    // 2. share.echomusic.fun URL normalization & fail-fast playlist/privacy classification
    @Test
    fun urlUnwrapper_normalizesEchoMusicLinksAndDetectsPlaylists() {
        val plRaw = "https://share.echomusic.fun/playlist?list=LM"
        val plNorm = UrlUnwrapper.unwrap(plRaw)
        assertEquals("https://music.youtube.com/playlist?list=LM", plNorm)
        assertTrue(UrlUnwrapper.isExplicitPlaylistUrl(plRaw))
        assertTrue(UrlUnwrapper.isAccountOnlyPlaylistUrl(plRaw))

        val publicPl = "https://share.echomusic.fun/playlist?list=PL1234567890abcdef"
        assertEquals("https://music.youtube.com/playlist?list=PL1234567890abcdef", UrlUnwrapper.unwrap(publicPl))
        assertTrue(UrlUnwrapper.isExplicitPlaylistUrl(publicPl))
        assertFalse(UrlUnwrapper.isAccountOnlyPlaylistUrl(publicPl))

        val watchRaw = "https://share.echomusic.fun/watch?v=dQw4w9WgXcQ&list=RD123"
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RD123", UrlUnwrapper.unwrap(watchRaw))
        assertFalse(UrlUnwrapper.isExplicitPlaylistUrl(watchRaw))
    }

    @Test
    fun smartDownloadExecutor_failsFastOnPrivateMissingAndSignInPlaylistErrors() {
        val errors = listOf(
            "ERROR: [youtube:tab] LM: The playlist does not exist.",
            "This playlist is private.",
            "This playlist is unviewable.",
            "ERROR: Sign in to confirm your age",
            "ERROR: Private video",
        )
        errors.forEach { msg ->
            assertEquals(
                "Expected FATAL_NO_RETRY for: $msg",
                DownloadErrorDiagnosis.FATAL_NO_RETRY,
                SmartDownloadExecutor.classifyDownloadError(msg, hadDownloadedBytes = false, usedAria2OrParallel = false),
            )
            val friendly = SmartDownloadExecutor.buildPlaylistAccessErrorMessage(msg)
            assertNotNull("Expected actionable message for: $msg", friendly)
            assertTrue(friendly!!.contains("cookies.txt"))
        }
    }

    // 3. Shared 7-speed list + UiStyle persistence round-trip
    @Test
    fun playbackSpeedOptions_hasAllSevenSpeedsInOrder() {
        assertEquals(
            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f),
            PlaybackSpeedOptions.ALL,
        )
    }

    @Test
    fun uiStyle_roundTripsViaAppSettingsJson() {
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
        UiStyle.entries.forEach { style ->
            val original = AppSettings(uiStyle = style)
            val encoded = json.encodeToString(original)
            val decoded = json.decodeFromString<AppSettings>(encoded)
            assertEquals(style, decoded.uiStyle)
        }
        val normalized = SettingsRepository.normalizeAppSettings(
            raw = AppSettings(uiStyle = UiStyle.INDUSTRIAL_CYBERPUNK),
            hasCookiesFile = false,
            hasGeminiApiKey = false,
        )
        assertEquals(UiStyle.INDUSTRIAL_CYBERPUNK, normalized.uiStyle)
    }

    // 4. Cookies excluded from Layout .json backup
    @Test
    fun layoutBackupJson_excludesCookiesAndSecrets() {
        val backup = LibraryLayoutBackupCodec.buildBackup(
            prefs = LibraryPrefsState(),
            videoUploadDates = emptyMap(),
        )
        val encoded = LibraryLayoutBackupCodec.encode(backup)
        assertFalse(encoded.contains("yt_cookies", ignoreCase = true))
        assertFalse(encoded.contains("cookies.txt", ignoreCase = true))
        assertFalse(encoded.contains("cookies", ignoreCase = true))
        assertFalse(encoded.contains("hasCookiesFile", ignoreCase = true))
        assertFalse(encoded.contains("geminiApiKey", ignoreCase = true))
        assertFalse(encoded.contains("oauthToken", ignoreCase = true))
        assertFalse(encoded.contains("accessToken", ignoreCase = true))
    }
}
