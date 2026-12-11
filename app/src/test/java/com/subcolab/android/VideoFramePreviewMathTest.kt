package com.subcolab.android

import com.subcolab.android.player.ScrubPreviewMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFramePreviewMathTest {

    @Test
    fun `horizontal scrub target scales smoothly and clamps to video bounds`() {
        // 10-minute video -> sweep is 25% = 150s across full width
        val mid = ScrubPreviewMath.computeHorizontalScrubTargetSec(
            startSec = 100.0,
            totalDragPx = 500f,
            surfaceWidthPx = 1000f,
            durationSec = 600.0,
        )
        assertEquals(175.0, mid, 0.01)

        // Swiping past start clamps at 0.0
        val clampedStart = ScrubPreviewMath.computeHorizontalScrubTargetSec(
            startSec = 10.0,
            totalDragPx = -800f,
            surfaceWidthPx = 1000f,
            durationSec = 600.0,
        )
        assertEquals(0.0, clampedStart, 0.001)

        // Swiping past duration clamps at durationSec
        val clampedEnd = ScrubPreviewMath.computeHorizontalScrubTargetSec(
            startSec = 580.0,
            totalDragPx = 800f,
            surfaceWidthPx = 1000f,
            durationSec = 600.0,
        )
        assertEquals(600.0, clampedEnd, 0.001)

        // Short 20s clip sweeps full 20s across screen width
        val shortClip = ScrubPreviewMath.computeHorizontalScrubTargetSec(
            startSec = 5.0,
            totalDragPx = 500f,
            surfaceWidthPx = 1000f,
            durationSec = 20.0,
        )
        assertEquals(15.0, shortClip, 0.01)

        // Long 2-hour movie caps full-width sweep at 180s for precise control
        val longMovie = ScrubPreviewMath.computeHorizontalScrubTargetSec(
            startSec = 1000.0,
            totalDragPx = 1000f,
            surfaceWidthPx = 1000f,
            durationSec = 7200.0,
        )
        assertEquals(1180.0, longMovie, 0.01)
    }

    @Test
    fun `preview time bucket quantization adapts to video duration`() {
        assertEquals(14L, ScrubPreviewMath.quantizePreviewBucketSec(14.3, 120.0))
        assertEquals(16L, ScrubPreviewMath.quantizePreviewBucketSec(15.2, 600.0))
        assertEquals(18L, ScrubPreviewMath.quantizePreviewBucketSec(17.4, 3600.0))
        assertTrue(ScrubPreviewMath.quantizePreviewBucketSec(-5.0, 120.0) == 0L)
    }

    @Test
    fun `formatScrubDeltaSec formats positive negative and hour-long deltas cleanly`() {
        assertEquals("+00:15", ScrubPreviewMath.formatScrubDeltaSec(15.0))
        assertEquals("-01:05", ScrubPreviewMath.formatScrubDeltaSec(-65.0))
        assertEquals("+00:00", ScrubPreviewMath.formatScrubDeltaSec(0.0))
        assertEquals("+1:02:03", ScrubPreviewMath.formatScrubDeltaSec(3723.0))
    }
}
