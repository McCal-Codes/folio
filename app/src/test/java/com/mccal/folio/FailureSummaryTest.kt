package com.mccal.folio

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The failure summary is what the user reads before sharing, and the only thing Share Summary sends. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FailureSummaryTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private val crash = "Folio crash report\nTime: 2026-12-20T08:15:42.123\nFolio: 0.8.0\nDevice: x\nThread: main\nRan: 12 s\n\n" +
        "java.lang.IllegalStateException: secret message about /sdcard/private\n\tat a.b.C.d(C.kt:1)\nBefore it:\nopened Home"

    @Test fun `a crash names what stopped, when, the error and how long it ran`() {
        val s = FailureSummary.parse(crash)
        assertEquals(FailureSummary.Kind.CRASH, s.kind)
        assertEquals("2026-12-20 08:15", s.whenText)
        assertEquals("java.lang.IllegalStateException", s.reason)
        assertEquals(12, s.ranSeconds)
    }

    @Test fun `the text holds no message, stack or trail`() {
        val text = FailureSummary.parse(crash).text(context)
        assertEquals("Folio crashed\nWhen: 2026-12-20 08:15\nReason: java.lang.IllegalStateException\nHad run for 12 seconds", text)
        assertFalse(text.contains("secret") || text.contains("opened Home") || text.contains("C.kt"))
    }

    @Test fun `a freeze reads its reason line, and a report without a run time leaves that line out`() {
        val s = FailureSummary.parse("Folio stopped responding (freeze)\nWhen: 2026-12-21T01:02:03\nReason: user request (status 0, importance 100)\nMemory: 1 MB")
        assertEquals(FailureSummary.Kind.FREEZE, s.kind)
        assertEquals("user request", s.reason)
        assertNull(s.ranSeconds)
        assertTrue(s.lines(context).none { it.startsWith("Had run") })
    }

    @Test fun `a restart has no reason line`() {
        val s = FailureSummary.parse("Phone restarted while Folio was on screen\nFolio last seen: 2026-11-23T08:00:00; phone started again: 2026-11-23T08:02:00\n")
        assertEquals(FailureSummary.Kind.RESTART, s.kind)
        assertEquals("2026-11-23 08:00", s.whenText)
        assertNull(s.reason)
    }

    @Test fun `a crash report written now carries the run time the summary reads`() {
        SafeMode.onStart(context)
        val report = CrashLog.report(context, "main", RuntimeException("x"))
        assertTrue(FailureSummary.parse(report).ranSeconds != null)
    }

    @Test fun `delete removes only the report it was given`() {
        CrashLog.clear(context)
        CrashLog.save(context, "crash", crash)
        val file = CrashLog.reports(context).single()
        CrashLog.delete(file)
        assertTrue(CrashLog.reports(context).isEmpty())
    }
}
