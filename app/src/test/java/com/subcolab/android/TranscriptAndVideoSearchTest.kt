package com.subcolab.android

import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.LyricsCueGroup
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.PlaybackSpeedOptions
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.SavedPack
import com.subcolab.android.model.TranscriptFontFamily
import com.subcolab.android.model.TranscriptHelpers
import com.subcolab.android.model.VideoSearchHelper
import com.subcolab.android.ui.screens.formatPodcastSpeedLabel
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptAndVideoSearchTest {

    @Test
    fun `PlaybackSpeedOptions exposes all 7 speeds and formats labels consistently`() {
        val expectedSpeeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val expectedLabels = listOf("0.5x", "0.75x", "1.0x", "1.25x", "1.5x", "1.75x", "2.0x")

        assertEquals(expectedSpeeds, PlaybackSpeedOptions.ALL)
        assertEquals(expectedLabels, PlaybackSpeedOptions.ALL.map { PlaybackSpeedOptions.format(it) })
        assertEquals(expectedLabels, PlaybackSpeedOptions.ALL.map { formatPodcastSpeedLabel(it) })
        assertEquals("2.5x", PlaybackSpeedOptions.format(2.5f))
        assertEquals("3.0x", PlaybackSpeedOptions.format(3.0f))
    }

    @Test
    fun `TranscriptHelpers merges orphan fragments while preserving startMs and strips timestamps on export`() {
        val rawLines = listOf(
            LyricsLine(startMs = 1_000L, endMs = 1_600L, text = "1\n00:00:01,000 --> 00:00:01,600\nSo"),
            LyricsLine(startMs = 1_600L, endMs = 5_000L, text = "[00:01.60] welcome back to the deep dive episode on systems engineering."),
            LyricsLine(startMs = 5_200L, endMs = 9_000L, text = "We talked about latency budgets for mobile apps"),
            LyricsLine(startMs = 9_000L, endMs = 9_500L, text = "today."),
            LyricsLine(startMs = 10_000L, endMs = 12_000L, text = "00:00:10,000 --> 00:00:12,000\n42"),
        )

        val paragraphs = TranscriptHelpers.buildReaderParagraphs(rawLines)

        // Leading orphan ("So") merges forward keeping startMs = 1_000L; trailing orphan ("today.") merges backward keeping startMs = 5_200L;
        // pure numeric/timestamp line ("42") is stripped cleanly.
        assertEquals(2, paragraphs.size)
        assertEquals(1_000L, paragraphs[0].startMs)
        assertEquals(5_000L, paragraphs[0].endMs)
        assertEquals("So welcome back to the deep dive episode on systems engineering.", paragraphs[0].text)

        assertEquals(5_200L, paragraphs[1].startMs)
        assertEquals(9_500L, paragraphs[1].endMs)
        assertEquals("We talked about latency budgets for mobile apps today.", paragraphs[1].text)

        // Active paragraph lookup (including gap fallback)
        assertEquals(-1, TranscriptHelpers.findActiveParagraphIndex(paragraphs, -1L))
        assertEquals(0, TranscriptHelpers.findActiveParagraphIndex(paragraphs, 2_500L))
        assertEquals(0, TranscriptHelpers.findActiveParagraphIndex(paragraphs, 5_100L))
        assertEquals(1, TranscriptHelpers.findActiveParagraphIndex(paragraphs, 9_200L))
        assertEquals(1, TranscriptHelpers.findActiveParagraphIndex(paragraphs, 15_000L))

        // Plain-text .txt export has blank-line-separated paragraphs and zero SRT indices or '-->' arrows
        val exported = TranscriptHelpers.buildPlainTextExport(lines = rawLines, isPodcast = true)
        assertFalse(exported.contains("-->"))
        assertFalse(exported.contains("[00:01.60]"))
        assertEquals(
            "So welcome back to the deep dive episode on systems engineering.\n\n" +
                "We talked about latency budgets for mobile apps today.",
            exported,
        )

        // Interleaved export also strips metadata cleanly
        val interleaved = listOf(
            LyricsCueGroup(
                startMs = 0L,
                endMs = 2_000L,
                originalText = "1\n00:00:00,000 --> 00:00:02,000\nBonjour",
                englishText = "Hello",
            ),
        )
        assertEquals(
            "Bonjour\nHello",
            TranscriptHelpers.buildPlainTextExport(lines = emptyList(), interleavedGroups = interleaved, isPodcast = true),
        )

        // Filename sanitization & source labels
        assertEquals(
            "Ep._12_AI_Systems_transcript.txt",
            TranscriptHelpers.sanitizeTranscriptFileName("  Ep. 12: AI / Systems!! "),
        )
        assertEquals("episode_transcript.txt", TranscriptHelpers.sanitizeTranscriptFileName("   ///   "))

        assertEquals("Embedded Transcript", TranscriptHelpers.formatSourceLabel("Embedded / Video Subtitles", isPodcast = true))
        assertEquals("Embedded / Video Subtitles", TranscriptHelpers.formatSourceLabel("Embedded / Video Subtitles", isPodcast = false))
        assertEquals("Whisper Transcript", TranscriptHelpers.formatSourceLabel("Whisper AI (Cached)", isPodcast = true))
        assertNull(TranscriptHelpers.formatSourceLabel("   ", isPodcast = true))
    }

    @Test
    fun `Transcript font and text-size preferences map bundled fonts, clamp, and round-trip via JSON`() {
        assertEquals(
            listOf("Sans", "Serif", "Mono", "System"),
            TranscriptFontFamily.entries.map { it.label },
        )
        assertEquals("transcript_sans", TranscriptFontFamily.SANS.bundledFontResName)
        assertEquals("transcript_serif", TranscriptFontFamily.SERIF.bundledFontResName)
        assertEquals("transcript_mono", TranscriptFontFamily.MONO.bundledFontResName)
        assertNull(TranscriptFontFamily.SYSTEM.bundledFontResName)
        assertEquals(TranscriptFontFamily.SANS, LibraryPrefsState().transcriptFontFamily)
        assertEquals(16, LibraryPrefsState().transcriptTextSizeSp)

        assertEquals(14, TranscriptHelpers.clampTextSizeSp(8))
        assertEquals(14, TranscriptHelpers.clampTextSizeSp(14))
        assertEquals(18, TranscriptHelpers.clampTextSizeSp(18))
        assertEquals(22, TranscriptHelpers.clampTextSizeSp(22))
        assertEquals(22, TranscriptHelpers.clampTextSizeSp(36))

        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val original = LibraryPrefsState(
            transcriptFontFamily = TranscriptFontFamily.SERIF,
            transcriptTextSizeSp = 20,
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<LibraryPrefsState>(encoded)
        assertEquals(TranscriptFontFamily.SERIF, decoded.transcriptFontFamily)
        assertEquals(20, decoded.transcriptTextSizeSp)

        // Backwards compatibility when older saved JSON omits the new transcript fields
        val legacy = json.decodeFromString<LibraryPrefsState>("""{"podcastPlaybackSpeed":1.25}""")
        assertEquals(1.25f, legacy.podcastPlaybackSpeed, 0.001f)
        assertEquals(TranscriptFontFamily.SANS, legacy.transcriptFontFamily)
        assertEquals(16, legacy.transcriptTextSizeSp)
    }

    @Test
    fun `TranscriptHelpers resolves target cue immediately on forward and backward 10s seeks`() {
        val paragraphs = TranscriptHelpers.buildReaderParagraphs(
            listOf(
                LyricsLine(startMs = 5_000L, endMs = 12_000L, text = "Intro welcome to the show."),
                LyricsLine(startMs = 13_000L, endMs = 20_000L, text = "First segment covers architecture."),
                LyricsLine(startMs = 21_000L, endMs = 30_000L, text = "Second segment covers memory budgets."),
                LyricsLine(startMs = 31_000L, endMs = 45_000L, text = "Third segment covers audio latency."),
                LyricsLine(startMs = 46_000L, endMs = 60_000L, text = "Closing thoughts and summary."),
            ),
        )
        val groups = listOf(
            LyricsCueGroup(startMs = 5_000L, endMs = 12_000L, originalText = "Intro"),
            LyricsCueGroup(startMs = 13_000L, endMs = 20_000L, originalText = "Seg 1"),
            LyricsCueGroup(startMs = 21_000L, endMs = 30_000L, originalText = "Seg 2"),
            LyricsCueGroup(startMs = 31_000L, endMs = 45_000L, originalText = "Seg 3"),
            LyricsCueGroup(startMs = 46_000L, endMs = 60_000L, originalText = "Outro"),
        )

        // Forward +10s jumps directly to new sentence
        assertEquals(
            1,
            TranscriptHelpers.findSeekTargetParagraphIndex(paragraphs, currentPositionMs = 6_000L, deltaMs = 10_000L, durationMs = 60_000L),
        )
        assertEquals(
            3,
            TranscriptHelpers.findSeekTargetParagraphIndex(paragraphs, currentPositionMs = 25_000L, deltaMs = 10_000L, durationMs = 60_000L),
        )
        assertEquals(
            4,
            TranscriptHelpers.findSeekTargetParagraphIndex(paragraphs, currentPositionMs = 55_000L, deltaMs = 10_000L, durationMs = 60_000L),
        )

        // Backward -10s jumps back cleanly, and clamps to 0ms before first cue (-1)
        assertEquals(
            2,
            TranscriptHelpers.findSeekTargetParagraphIndex(paragraphs, currentPositionMs = 35_000L, deltaMs = -10_000L, durationMs = 60_000L),
        )
        assertEquals(
            -1,
            TranscriptHelpers.findSeekTargetParagraphIndex(paragraphs, currentPositionMs = 6_000L, deltaMs = -10_000L, durationMs = 60_000L),
        )

        // Gap fallback (between 20_000 and 21_000 -> lands on previous started cue 1)
        assertEquals(
            1,
            TranscriptHelpers.findSeekTargetParagraphIndex(paragraphs, currentPositionMs = 10_500L, deltaMs = 10_000L, durationMs = 60_000L),
        )

        // Interleaved cue groups match identical seek math
        assertEquals(
            3,
            TranscriptHelpers.findSeekTargetGroupIndex(groups, currentPositionMs = 25_000L, deltaMs = 10_000L, durationMs = 60_000L),
        )
        assertEquals(
            0,
            TranscriptHelpers.findSeekTargetGroupIndex(groups, currentPositionMs = 18_000L, deltaMs = -10_000L, durationMs = 60_000L),
        )
        assertEquals(
            4,
            TranscriptHelpers.findSeekTargetGroupIndex(groups, currentPositionMs = 58_000L, deltaMs = 10_000L, durationMs = 60_000L),
        )
        assertEquals(
            -1,
            TranscriptHelpers.findSeekTargetGroupIndex(emptyList(), currentPositionMs = 5_000L, deltaMs = 10_000L),
        )
    }

    @Test
    fun `VideoSearchHelper filters in-memory at root and inside nested folders`() {
        val packRoot = SavedPack(
            id = "p_root",
            titleSlug = "Kotlin_Coroutines_Intro",
            sourceUrl = "https://example.com/1",
            sourceLang = "en",
            artist = "JetBrains",
            createdAtMs = 1L,
        )
        val packParent = SavedPack(
            id = "p_parent",
            titleSlug = "Tokyo_Street_Food",
            sourceUrl = "https://example.com/2",
            sourceLang = "ja",
            artist = "Nomad Eats",
            createdAtMs = 2L,
        )
        val packChild = SavedPack(
            id = "p_child",
            titleSlug = "Kyoto_Ramen_Guide",
            sourceUrl = "https://example.com/3",
            sourceLang = "ja",
            artist = "Chef Ken",
            createdAtMs = 3L,
        )
        val packOther = SavedPack(
            id = "p_other",
            titleSlug = "Alpine_Hike",
            sourceUrl = "https://example.com/4",
            sourceLang = "de",
            artist = "Trail Cam",
            createdAtMs = 4L,
        )

        val folderTravel = PodcastFolder(
            id = "f_travel",
            name = "Japan Trip",
            itemKeys = listOf("p_parent"),
        )
        val folderFood = PodcastFolder(
            id = "f_food",
            name = "Ramen Spots",
            parentFolderId = "f_travel",
            itemKeys = listOf("p_child"),
        )
        val folderNature = PodcastFolder(
            id = "f_nature",
            name = "Mountains",
            itemKeys = listOf("p_other"),
        )

        val allPacks = listOf(packRoot, packParent, packChild, packOther)
        val allFolders = listOf(folderTravel, folderFood, folderNature)
        val packsById = allPacks.associateBy { it.effectiveId }

        // Blank query preserves normal scoped browsing
        assertEquals(
            listOf("p_root"),
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = null, query = "   ").map { it.effectiveId },
        )
        assertEquals(
            listOf("p_parent"),
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = folderTravel, query = "").map { it.effectiveId },
        )

        // Root search matches nested pack by title (case-insensitive) and matches its ancestor folder
        assertEquals(
            listOf("p_child"),
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = null, query = "kyoto").map { it.effectiveId },
        )
        assertEquals(
            listOf("f_travel"),
            VideoSearchHelper.filterChildFolders(allFolders, listOf(folderTravel, folderNature), packsById, "kyoto").map { it.id },
        )

        // Root search matches by folder name
        assertEquals(
            listOf("p_other"),
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = null, query = "mountains").map { it.effectiveId },
        )

        // Root search matches by artist / channel
        assertEquals(
            listOf("p_root"),
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = null, query = "jetbrains").map { it.effectiveId },
        )

        // Nested folder search finds descendant items inside subfolders but excludes unrelated folders
        assertEquals(
            listOf("p_child"),
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = folderTravel, query = "ramen").map { it.effectiveId },
        )
        assertTrue(
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = folderTravel, query = "coroutines").isEmpty(),
        )

        // Non-matching query returns empty lists
        assertTrue(
            VideoSearchHelper.filterPacksInScope(allPacks, allFolders, activeFolder = null, query = "nonexistent_xyz").isEmpty(),
        )
        assertTrue(
            VideoSearchHelper.filterChildFolders(allFolders, listOf(folderTravel, folderNature), packsById, "nonexistent_xyz").isEmpty(),
        )
    }
}
