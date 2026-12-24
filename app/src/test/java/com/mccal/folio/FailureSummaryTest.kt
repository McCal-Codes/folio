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
        assertEquals("2026-12-20T08:15", s.whenText)
        assertEquals("java.lang.IllegalStateException", s.reason)
        assertEquals(12, s.ranSeconds)
    }

    @Test fun `the text holds no message, stack or trail`() {
        val text = FailureSummary.parse(crash).text(context)
        val local = java.time.LocalDateTime.of(2026, 12, 20, 8, 15).format(java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)
            .withLocale(context.resources.configuration.locales[0]))
        assertEquals("Folio crashed\nWhen: $local\nReason: IllegalStateException\nHad run for 12 seconds", text)
        assertFalse(text.contains("secret") || text.contains("opened Home") || text.contains("C.kt"))
    }

    @Test fun `blank lines in the process or widget part do not become the reason, and an old report without an Error line still reads`() {
        val blanky = "Folio crash report\nTime: 2026-12-20T08:15:42\nThread: main\nError: java.lang.IllegalStateException\nProcess: secret.process\n\nWidgets: secret widget\n\njava.lang.IllegalStateException: m\n\tat a.b(C.kt:1)"
        assertEquals("java.lang.IllegalStateException", FailureSummary.parse(blanky).reason)
        val old = blanky.replace("Error: java.lang.IllegalStateException\n", "")
        assertEquals("java.lang.IllegalStateException", FailureSummary.parse(old).reason)
    }

    @Test fun `no run time is reported before Folio has started`() {
        assertNull(SafeMode.ranSeconds(since = 0L, now = 5_000_000L))
        assertEquals(12, SafeMode.ranSeconds(since = 1_000L, now = 13_500L))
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
        assertEquals("2026-11-23T08:00", s.whenText)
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

class FailureGroupsTest {
    private fun crash(reason: String, at: String) = FailureSummary(FailureSummary.Kind.CRASH, at, reason, null)

    @Test fun `groups count by kind and reason, and the newest failure's group is first`() {
        val groups = failureGroups(listOf(
            crash("java.lang.IllegalStateException", "2026-12-21 09:00"),
            FailureSummary(FailureSummary.Kind.FREEZE, "2026-12-20 10:00", "user request", null),
            crash("java.lang.IllegalStateException", "2026-12-19 08:00"),
        ))
        assertEquals(listOf(2, 1), groups.map { it.count })
        assertEquals(FailureSummary.Kind.CRASH, groups.first().kind)
        assertEquals("2026-12-21 09:00", groups.first().latest)
    }

    @Test fun `different errors in the same kind stay apart`() {
        assertEquals(2, failureGroups(listOf(crash("A", "x"), crash("B", "y"))).size)
    }

    @Test fun `an error shows by its short name, the full class staying in the report`() {
        assertEquals("CrashedByAdbException", shortErrorName("android.app.RemoteServiceException\$CrashedByAdbException"))
        assertEquals("IllegalStateException", shortErrorName("java.lang.IllegalStateException"))
        assertEquals("Worker", shortErrorName("com.mccal.folio.Worker\$1"))
        assertEquals("Plain", shortErrorName("Plain"))
    }
}
