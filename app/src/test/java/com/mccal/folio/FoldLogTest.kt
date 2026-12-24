package com.mccal.folio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fold log a bug report carries: one line a fold, the numbers that say "choppy" first, and nothing kept past the last few. */
class FoldLogTest {
    @After fun clear() = FoldLog.clearForTest()

    @Test fun `a fold reads as one line, frames before steps before settings`() {
        val line = foldLine("23:41:07", closing = true, totalMs = 912, frames = 104, slowestMs = 18.6f, slowFrames = 0,
            marks = listOf("asked for the cover" to 12L, "Home on the cover, ahead of the hinge" to 298L, "shut" to 655L),
            setup = "Duo Clip, hinge in steps, dual-screen on, cover first")
        assertEquals("23:41:07 close, 912 ms, 104 frames (slowest 19 ms, 0 over 20 ms): asked for the cover +12, " +
            "Home on the cover, ahead of the hinge +298, shut +655 | Duo Clip, hinge in steps, dual-screen on, cover first", line)
    }

    @Test fun `a fold with no frames or steps still reads`() {
        assertEquals("09:00:00 open, 40 ms, 0 frames", foldLine("09:00:00", closing = false, totalMs = 40, frames = 0, slowestMs = 0f,
            slowFrames = 0, marks = emptyList(), setup = ""))
    }

    @Test fun `frames are counted, the slowest is kept and late ones are counted`() {
        FoldLog.begin(1_000, closing = true, setup = "")
        listOf(8.3f, 8.4f, 31f, 8.3f, 22f).forEach(FoldLog::frame)
        val line = FoldLog.end(1_500)!!
        assertTrue(line, line.contains("close, 500 ms, 5 frames (slowest 31 ms, 2 over 20 ms)"))
    }

    @Test fun `long frames are placed in the fold, and named work is added up`() {
        FoldLog.begin(1_000, closing = false, setup = "")
        FoldLog.frame(8.3f, 1_010)
        FoldLog.frame(312f, 1_400)
        FoldLog.frame(8.3f, 1_410)
        FoldLog.frame(64f, 1_480)
        FoldLog.work("widget views", 120); FoldLog.work("widget views", 95); FoldLog.work("picture of the screen", 7)
        val line = FoldLog.end(2_000)!!
        assertTrue(line, line.contains("(slowest 312 ms, 2 over 20 ms), long frames 312 ms ending +400, 64 ms ending +480, work widget views x2 215 ms, picture of the screen x1 7 ms"))
        // A frame with no time, as older callers give, is still counted but cannot be placed.
        FoldLog.begin(5_000, closing = true, setup = "")
        FoldLog.frame(200f)
        assertTrue(!FoldLog.end(5_300)!!.contains("long frames"))
        FoldLog.work("nothing", 5)
        assertNull("work outside a fold is not kept", FoldLog.end(6_000))
    }

    @Test fun `a step is counted once, at its first time`() {
        FoldLog.begin(1_000, closing = true, setup = "")
        FoldLog.mark("shut", 1_640)
        FoldLog.mark("shut", 1_900)
        val line = FoldLog.end(2_000)!!
        assertTrue(line, line.endsWith(": shut +640"))
    }

    @Test fun `nothing is recorded outside a fold`() {
        FoldLog.mark("shut", 5)
        FoldLog.frame(40f)
        assertNull(FoldLog.end(10))
        assertTrue(FoldLog.report().contains("no fold since Folio started"))
    }

    @Test fun `only the last few folds are kept, oldest first`() {
        repeat(FoldLog.KEEP + 3) { i -> FoldLog.begin(i * 1_000L, closing = true, setup = "fold $i"); FoldLog.end(i * 1_000L + 500) }
        val report = FoldLog.report().lines().drop(1)
        assertEquals(FoldLog.KEEP, report.size)
        assertTrue(report.first().endsWith("fold 3"))
        assertTrue(report.last().endsWith("fold ${FoldLog.KEEP + 2}"))
    }

    @Test fun `a second begin does not restart the fold under way`() {
        FoldLog.begin(1_000, closing = true, setup = "first")
        FoldLog.begin(1_200, closing = false, setup = "second")
        val line = FoldLog.end(1_500)!!
        assertTrue(line, line.contains(" close, 500 ms") && line.endsWith("first"))
    }

    @Test fun `Dual-screen fold events become steps, and chatter does not`() {
        assertEquals("asked for the cover", dualStep("transfer request"))
        assertEquals("cover granted", dualStep("transfer started"))
        assertEquals("fold given up", dualStep("cover first abandoned"))
        assertEquals("preview drawn", dualStep("first draw"))
        for (chatter in listOf("watch", "capability", "home window focus", "closing started", "home layout switch", "handoff", "release"))
            assertNull(chatter, dualStep(chatter))
    }

    @Test fun `the settings line says what a reader needs and leaves out the defaults`() {
        assertEquals("Duo Clip, hinge in steps, dual-screen on, cover first",
            foldSetup(effectOn = true, duoClip = true, angleEstimated = true, stayAwake = true, dualOn = true, testPattern = false, canTransfer = true, reduceMotion = false))
        assertEquals("another look, hinge continuous, dual-screen on, preview, stay awake off, Reduce Motion",
            foldSetup(effectOn = true, duoClip = false, angleEstimated = false, stayAwake = false, dualOn = true, testPattern = false, canTransfer = false, reduceMotion = true))
        assertEquals("effect off, hinge in steps",
            foldSetup(effectOn = false, duoClip = true, angleEstimated = true, stayAwake = true, dualOn = false, testPattern = false, canTransfer = true, reduceMotion = false))
        assertFalse(foldSetup(true, true, true, true, dualOn = true, testPattern = true, canTransfer = true, reduceMotion = false).contains("cover first"))
    }
}
