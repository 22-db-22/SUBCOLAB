package com.subcolab.android.model

import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin zero-GPU offline matcher mapping standalone Whisper transcript timestamps
 * (`transcript.json`) onto actual attached eBook sentences (`ebook_sync.json`).
 *
 * Design:
 * - Zero Android dependencies, zero network/GPU usage.
 * - Flattens transcript segments into a contiguous token stream with interpolated
 *   per-word timestamps (`wordStartMs` / `wordEndMs`).
 * - Builds a lightweight trigram inverted index (`HashMap<Long, IntArray>`) using 64-bit
 *   FNV-1a hashes so ~7,000 Whisper lines (~110k words) match in ~1–2s on `Dispatchers.Default`.
 * - Front-matter safe: before locking the first anchor, searches the full transcript so
 *   extra Forewords/publisher intros are cleanly skipped; unmatched eBook sentences are
 *   omitted instead of assigned bogus timestamps.
 */
object LocalTranscriptMatcher {

    data class MatchStats(
        val totalEbookSentences: Int,
        val matchedSentences: Int,
        val skippedLeadingSentences: Int,
        val matchPercent: Int,
        val elapsedMs: Long,
    )

    data class MatchResult(
        val syncMap: AudiobookSyncMap,
        val stats: MatchStats,
    )

    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9']+""")
    private val WS_REGEX = Regex("""\s+""")
    private const val MIN_ANCHOR_SCORE = 0.56f
    private const val MIN_FOLLOW_SCORE = 0.40f
    private const val MAX_LOCAL_LOOKAHEAD_WORDS = 2_400
    private const val LOCAL_LOOKBEHIND_WORDS = 160
    private const val MAX_POSTINGS_PER_GRAM = 64

    fun tokenizeForMatch(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val folded = raw
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u201C', ' ')
            .replace('\u201D', ' ')
            .replace('\u2014', ' ')
            .replace('\u2013', ' ')
            .replace('-', ' ')
        val nfkd = Normalizer.normalize(folded, Normalizer.Form.NFKD)
        val sb = StringBuilder(nfkd.length)
        for (ch in nfkd) {
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(ch.lowercaseChar())
            }
        }
        val cleaned = NON_ALNUM_REGEX.replace(sb.toString(), " ")
        return WS_REGEX.split(cleaned.trim()).filter { token ->
            token.isNotEmpty() && token != "'"
        }.map { it.trim('\'') }.filter { it.isNotEmpty() }
    }

    private fun gramHash(t0: String, t1: String, t2: String): Long {
        var h = -0x340d631b7bdddcdbL // FNV-1a 64-bit offset basis
        for (tok in arrayOf(t0, t1, t2)) {
            for (i in tok.indices) {
                h = h xor tok[i].code.toLong()
                h *= 0x100000001b3L
            }
            h = h xor 0x1fL
            h *= 0x100000001b3L
        }
        return h
    }

    private fun bigramHash(t0: String, t1: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (tok in arrayOf(t0, t1)) {
            for (i in tok.indices) {
                h = h xor tok[i].code.toLong()
                h *= 0x100000001b3L
            }
            h = h xor 0x1eL
            h *= 0x100000001b3L
        }
        return h
    }

    fun matchTranscriptToEbook(
        ebookSentences: List<EbookSentenceItem>,
        transcriptMap: AudiobookSyncMap,
        nowMsProvider: () -> Long = { System.currentTimeMillis() },
    ): MatchResult {
        val startedMs = nowMsProvider()
        if (ebookSentences.isEmpty() || transcriptMap.entries.isEmpty()) {
            val emptyMap = AudiobookSyncMap(
                version = 1,
                mode = AudiobookSyncMap.MODE_LOCAL_MATCH,
                isTranscriptOnly = false,
                ctcStatus = "local_match",
                ctcReason = if (ebookSentences.isEmpty()) "EMPTY_EBOOK" else "EMPTY_TRANSCRIPT",
                totalEbookSentences = ebookSentences.size,
                entries = emptyList(),
            )
            return MatchResult(
                syncMap = emptyMap,
                stats = MatchStats(
                    totalEbookSentences = ebookSentences.size,
                    matchedSentences = 0,
                    skippedLeadingSentences = ebookSentences.size,
                    matchPercent = 0,
                    elapsedMs = (nowMsProvider() - startedMs).coerceAtLeast(0L),
                ),
            )
        }

        // Flatten transcript segments into contiguous tokens with interpolated timestamps.
        val tokens = ArrayList<String>(transcriptMap.entries.size * 12)
        val startTimes = ArrayList<Long>(transcriptMap.entries.size * 12)
        val endTimes = ArrayList<Long>(transcriptMap.entries.size * 12)

        for (seg in transcriptMap.entries) {
            val segTokens = tokenizeForMatch(seg.text)
            if (segTokens.isEmpty()) continue
            val segStart = seg.startMs.coerceAtLeast(0L)
            val segEnd = max(segStart + 100L, seg.endMs)
            val span = segEnd - segStart
            val n = segTokens.size
            for (i in 0 until n) {
                val wStart = segStart + (span * i) / n
                val wEnd = max(wStart + 20L, segStart + (span * (i + 1)) / n)
                tokens.add(segTokens[i])
                startTimes.add(wStart)
                endTimes.add(wEnd)
            }
        }

        val totalWords = tokens.size
        if (totalWords == 0) {
            val emptyMap = AudiobookSyncMap(
                version = 1,
                mode = AudiobookSyncMap.MODE_LOCAL_MATCH,
                isTranscriptOnly = false,
                ctcStatus = "local_match",
                ctcReason = "EMPTY_TRANSCRIPT_TOKENS",
                totalEbookSentences = ebookSentences.size,
                entries = emptyList(),
            )
            return MatchResult(
                syncMap = emptyMap,
                stats = MatchStats(ebookSentences.size, 0, ebookSentences.size, 0, (nowMsProvider() - startedMs).coerceAtLeast(0L)),
            )
        }

        // Build compact inverted index for trigrams (plus bigrams for short sentences).
        val trigramTemp = HashMap<Long, MutableList<Int>>(min(totalWords, 65_536))
        for (i in 0 until totalWords - 2) {
            val h = gramHash(tokens[i], tokens[i + 1], tokens[i + 2])
            val list = trigramTemp[h]
            if (list == null) {
                trigramTemp[h] = mutableListOf(i)
            } else if (list.size < MAX_POSTINGS_PER_GRAM) {
                list.add(i)
            }
        }
        val bigramTemp = HashMap<Long, MutableList<Int>>(min(totalWords, 65_536))
        for (i in 0 until totalWords - 1) {
            val h = bigramHash(tokens[i], tokens[i + 1])
            val list = bigramTemp[h]
            if (list == null) {
                bigramTemp[h] = mutableListOf(i)
            } else if (list.size < MAX_POSTINGS_PER_GRAM) {
                list.add(i)
            }
        }

        var cursorWord = 0
        var anchorLocked = false
        var skippedLeading = 0
        var lastMatchedWordEnd = -1
        val matched = ArrayList<SyncMapEntry>(ebookSentences.size / 2 + 16)

        for (s in ebookSentences) {
            val sTokens = tokenizeForMatch(s.text)
            if (sTokens.size < 2) {
                if (!anchorLocked) skippedLeading++
                continue
            }

            val winLow = if (anchorLocked) max(0, cursorWord - LOCAL_LOOKBEHIND_WORDS) else 0
            val winHigh = if (anchorLocked) min(totalWords - 1, cursorWord + MAX_LOCAL_LOOKAHEAD_WORDS) else totalWords - 1

            // Gather candidate start positions using trigram / bigram voting.
            val votes = HashMap<Int, Int>(32)
            if (sTokens.size >= 3) {
                val maxGrams = min(sTokens.size - 2, 16)
                for (g in 0 until maxGrams) {
                    val h = gramHash(sTokens[g], sTokens[g + 1], sTokens[g + 2])
                    val postings = trigramTemp[h] ?: continue
                    for (pos in postings) {
                        if (pos in winLow..winHigh) {
                            val estStart = (pos - g).coerceIn(winLow, totalWords - 1)
                            votes[estStart] = (votes[estStart] ?: 0) + 2
                        }
                    }
                }
            }
            if (votes.isEmpty()) {
                val maxBg = min(sTokens.size - 1, 10)
                for (g in 0 until maxBg) {
                    val h = bigramHash(sTokens[g], sTokens[g + 1])
                    val postings = bigramTemp[h] ?: continue
                    for (pos in postings) {
                        if (pos in winLow..winHigh) {
                            val estStart = (pos - g).coerceIn(winLow, totalWords - 1)
                            votes[estStart] = (votes[estStart] ?: 0) + 1
                        }
                    }
                }
            }

            if (votes.isEmpty()) {
                if (!anchorLocked) skippedLeading++
                continue
            }

            // Score top candidate start offsets using token recall + bigram order bonus.
            val topCandidates = votes.entries
                .sortedByDescending { it.value }
                .take(10)

            val sTokenSet = sTokens.toHashSet()
            var bestScore = 0f
            var bestStart = -1
            var bestEnd = -1

            for (cand in topCandidates) {
                val cStart = cand.key.coerceIn(0, totalWords - 1)
                // Allow modest filler/expansion inside the matched window.
                val spanLen = min(totalWords - cStart, max(sTokens.size + 4, (sTokens.size * 1.35f).toInt()))
                val cEnd = (cStart + spanLen - 1).coerceIn(cStart, totalWords - 1)

                var hitTokens = 0
                val matchedLocal = HashSet<String>(sTokenSet.size * 2)
                for (w in cStart..cEnd) {
                    val tok = tokens[w]
                    if (tok in sTokenSet && matchedLocal.add(tok)) {
                        hitTokens++
                    }
                }
                val recall = hitTokens.toFloat() / sTokenSet.size.coerceAtLeast(1).toFloat()

                // Order-aware bigram agreement bonus prevents false positives from bag-of-words overlap.
                var orderedHits = 0
                val bgTotal = max(1, sTokens.size - 1)
                if (sTokens.size >= 2) {
                    var scanFrom = cStart
                    for (k in 0 until sTokens.size - 1) {
                        val a = sTokens[k]
                        val b = sTokens[k + 1]
                        for (w in scanFrom until cEnd) {
                            if (tokens[w] == a && tokens[w + 1] == b) {
                                orderedHits++
                                scanFrom = w + 1
                                break
                            }
                        }
                    }
                }
                val orderScore = orderedHits.toFloat() / bgTotal.toFloat()
                // Prefer candidates close to the monotonic cursor once anchored.
                val proximityPenalty = if (anchorLocked && cStart < lastMatchedWordEnd) {
                    0.18f
                } else if (anchorLocked) {
                    min(0.12f, ((cStart - cursorWord).coerceAtLeast(0).toFloat() / 4_000f))
                } else {
                    0f
                }
                val combined = (0.60f * recall + 0.40f * orderScore - proximityPenalty).coerceIn(0f, 1f)
                if (combined > bestScore) {
                    bestScore = combined
                    bestStart = cStart
                    // Trim trailing unmatched tokens so sentence endMs stays tight.
                    var tightEnd = cStart
                    for (w in cEnd downTo cStart) {
                        if (tokens[w] in sTokenSet) {
                            tightEnd = w
                            break
                        }
                    }
                    bestEnd = tightEnd.coerceIn(cStart, cEnd)
                }
            }

            val threshold = if (anchorLocked) MIN_FOLLOW_SCORE else MIN_ANCHOR_SCORE
            if (bestStart >= 0 && bestEnd >= bestStart && bestScore >= threshold) {
                val startMs = startTimes[bestStart]
                val endMs = max(startMs + 200L, endTimes[bestEnd])
                matched.add(
                    SyncMapEntry(
                        id = "c${s.chapterIndex}_s${s.sentenceIndex}",
                        chapterIndex = s.chapterIndex,
                        sentenceIndex = s.sentenceIndex,
                        text = s.text,
                        pageIndex = null,
                        bbox = null,
                        startMs = startMs,
                        endMs = endMs,
                        confidence = bestScore,
                    ),
                )
                anchorLocked = true
                cursorWord = (bestEnd + 1).coerceIn(0, totalWords - 1)
                lastMatchedWordEnd = bestEnd
            } else if (!anchorLocked) {
                skippedLeading++
            }
        }

        val sorted = matched.sortedBy { it.startMs }
        val pct = ((sorted.size.toDouble() / ebookSentences.size.coerceAtLeast(1).toDouble()) * 100.0)
            .coerceIn(0.0, 100.0)
            .toInt()
        val elapsed = (nowMsProvider() - startedMs).coerceAtLeast(0L)
        val syncMap = AudiobookSyncMap(
            version = 1,
            mode = AudiobookSyncMap.MODE_LOCAL_MATCH,
            isTranscriptOnly = false,
            ctcStatus = "local_match",
            ctcReason = "MATCHED_${pct}PCT_IN_${elapsed}MS",
            firstMatchedAudioMs = sorted.firstOrNull()?.startMs ?: 0L,
            lastMatchedAudioMs = sorted.lastOrNull()?.endMs ?: 0L,
            firstMatchedRef = sorted.firstOrNull()?.id,
            scannedPdfFallback = false,
            notice = "Matched locally from Whisper transcript (0 GPU).",
            totalEbookSentences = ebookSentences.size,
            entries = sorted,
        )
        return MatchResult(
            syncMap = syncMap,
            stats = MatchStats(
                totalEbookSentences = ebookSentences.size,
                matchedSentences = sorted.size,
                skippedLeadingSentences = skippedLeading,
                matchPercent = pct,
                elapsedMs = elapsed,
            ),
        )
    }
}
