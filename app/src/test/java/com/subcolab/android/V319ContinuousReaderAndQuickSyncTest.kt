package com.subcolab.android

import com.subcolab.android.model.AudiobookSyncMap
import com.subcolab.android.model.EbookChapterContent
import com.subcolab.android.model.EbookSentenceItem
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.FlattenedReaderItem
import com.subcolab.android.model.SyncMapEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V319ContinuousReaderAndQuickSyncTest {

    @Test
    fun continuousFlattenedDocument_preservesChapterOrderHeadersAndO1Lookup() {
        val chapters = listOf(
            EbookChapterContent(
                index = 0,
                title = "Titlepage",
                sentences = listOf(EbookSentenceItem(sentenceIndex = 0, chapterIndex = 0, text = "Title")),
            ),
            EbookChapterContent(
                index = 5,
                title = "Foreword",
                sentences = listOf(
                    EbookSentenceItem(sentenceIndex = 0, chapterIndex = 5, text = "Foreword line one."),
                    EbookSentenceItem(sentenceIndex = 1, chapterIndex = 5, text = "Foreword line two."),
                ),
            ),
            EbookChapterContent(
                index = 6,
                title = "Preface — The Secret of Using This Book",
                sentences = listOf(
                    EbookSentenceItem(sentenceIndex = 0, chapterIndex = 6, text = "Preface opening sentence."),
                ),
            ),
        )

        val doc = EbookSyncHelpers.flattenChaptersForContinuousReader(chapters, isTranscriptOnly = false)

        assertEquals(7, doc.items.size)
        assertEquals(3, doc.chapters.size)
        assertEquals(4, doc.totalSentences)
        assertTrue(doc.items[0] is FlattenedReaderItem.ChapterHeader)
        assertTrue(doc.items[2] is FlattenedReaderItem.ChapterHeader)
        assertTrue(doc.items[5] is FlattenedReaderItem.ChapterHeader)
        assertEquals(2, doc.chapterHeaderFlatIndex[5])
        assertEquals(5, doc.chapterHeaderFlatIndex[6])

        val active = SyncMapEntry(id = "c6_s0", chapterIndex = 6, sentenceIndex = 0, startMs = 120_000L, endMs = 124_000L)
        assertEquals(6, EbookSyncHelpers.resolveFlattenedItemIndex(doc, active, isTranscriptOnly = false))
        assertEquals(5, EbookSyncHelpers.resolveCurrentChapterHeader(doc, firstVisibleFlatIndex = 6)?.chapterIndex)
        assertEquals(5, EbookSyncHelpers.resolveCurrentChapterHeader(doc, firstVisibleFlatIndex = 3)?.chapterIndex)
    }

    @Test
    fun quickSyncRangeFromStart_alwaysStartsAtZero() {
        val total12h = 12L * 3_600_000L
        assertEquals(0L to 900_000L, EbookSyncHelpers.computeQuickSyncRangeFromStart(total12h))
        assertEquals(0L to 300_000L, EbookSyncHelpers.computeQuickSyncRangeFromStart(300_000L))
        assertEquals(0L to 900_000L, EbookSyncHelpers.computeQuickSyncRangeFromStart(0L))
    }

    @Test
    fun frontMatterFilter_excludesTitlepageCopyrightAndAllowsForewordPreface() {
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("Titlepage", "OEBPS/titlepage.xhtml"))
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("Title", "OEBPS/title.xhtml"))
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("Copyright Notice", "OEBPS/ch02.xhtml"))
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("Contents", "OEBPS/toc.xhtml"))
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("Dedication", "OEBPS/ded.xhtml"))
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("About the Author", "OEBPS/bio.xhtml"))
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("Praise for this Book", "OEBPS/praise.xhtml"))
        assertTrue(EbookSyncHelpers.isFrontMatterChapter("Half-Title", "OEBPS/half.xhtml"))

        assertFalse(EbookSyncHelpers.isFrontMatterChapter("05 Foreword", "OEBPS/ch05.xhtml"))
        assertFalse(EbookSyncHelpers.isFrontMatterChapter("06 Preface — The Secret of Using This Book", "OEBPS/ch06.xhtml"))
        assertFalse(EbookSyncHelpers.isFrontMatterChapter("Chapter 1: The Title of Success", "OEBPS/chapter01.xhtml"))
    }

    @Test
    fun timestampBoundsCheck_catches354619msAnd1254619msShiftOnZeroBased15mChunk() {
        val shifted = listOf(
            SyncMapEntry(id = "c0_s5", chapterIndex = 0, sentenceIndex = 5, startMs = 354_619L, endMs = 360_000L),
            SyncMapEntry(id = "c3_s28", chapterIndex = 3, sentenceIndex = 28, startMs = 1_248_000L, endMs = 1_254_619L),
        )
        val check = EbookSyncHelpers.validateChunkTimestampBounds(
            entries = shifted,
            chunkStartMs = 0L,
            chunkDurationMs = 900_000L,
            toleranceMs = 500L,
        )
        assertEquals(1, check.violationCount)
        assertEquals(1_254_619L, check.maxEndMs)
        assertEquals(900_000L, check.clampedEntries.last().endMs)
    }

    @Test
    fun outOfRangeLiveMessage_formatsExactRangeWhenOutsideSyncedWindow() {
        val syncMap = AudiobookSyncMap(
            mode = AudiobookSyncMap.MODE_CTC_ALIGNMENT,
            firstMatchedAudioMs = 0L,
            lastMatchedAudioMs = 900_000L,
            entries = listOf(
                SyncMapEntry(id = "c5_s0", chapterIndex = 5, sentenceIndex = 0, startMs = 0L, endMs = 5_000L),
                SyncMapEntry(id = "c6_s40", chapterIndex = 6, sentenceIndex = 40, startMs = 895_000L, endMs = 900_000L),
            ),
        )
        val pastMsg = EbookSyncHelpers.outOfRangeLiveMessage(syncMap, currentPosMs = 1_200_000L, syncOffsetMs = 0L)
        assertNotNull(pastMsg)
        assertEquals("Current position (20:00) is outside synced range (0:00–15:00)", pastMsg)

        val insideMsg = EbookSyncHelpers.outOfRangeLiveMessage(syncMap, currentPosMs = 365_000L, syncOffsetMs = 0L)
        assertNull(insideMsg)
    }
}
