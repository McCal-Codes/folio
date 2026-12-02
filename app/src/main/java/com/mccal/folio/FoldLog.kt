package com.mccal.folio

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What the last few folds did, so a bug report about the fold says more than "it looked off": which way the phone went, how long the
 * effect ran, how many frames it drew and how late the worst one was, and when each step happened (the cover asked for, Home arriving
 * on it, the hinge reading shut). One line a fold.
 *
 * It is kept in memory only and holds timings and Folio's own fold settings, nothing about the person or what is on the screen. It
 * leaves the phone only inside a report the person chooses to send (Diagnostics.kt), and each fold also adds its line to the report's
 * recent events.
 */
internal object FoldLog {
    /** How many folds are remembered. */
    const val KEEP = 8
    /** A frame later than this is one the eye can catch at 120 Hz, and is late at 60 Hz too. */
    const val SLOW_FRAME_MS = 20f
    private const val MAX_MARKS = 12

    private class Fold(val wallMs: Long, val startedAt: Long, val closing: Boolean, val setup: String) {
        val marks = ArrayList<Pair<String, Long>>()
        var frames = 0
        var slowestMs = 0f
        var slowFrames = 0
    }

    private val lines = ArrayDeque<String>()
    private var current: Fold? = null
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")

    /** The fold effect has started drawing. [setup]: Folio's fold settings and what the phone can do, in a few words. */
    @Synchronized fun begin(now: Long, closing: Boolean, setup: String) {
        if (current == null) current = Fold(System.currentTimeMillis(), now, closing, setup)
    }

    /** A step of the fold under way, counted once: the first time is the one that matters. */
    @Synchronized fun mark(name: String, now: Long) {
        val fold = current ?: return
        if (fold.marks.size < MAX_MARKS && fold.marks.none { it.first == name }) fold.marks += name to (now - fold.startedAt)
    }

    /** One frame of the effect, and how long after the one before it came. */
    @Synchronized fun frame(frameMs: Float) {
        val fold = current ?: return
        fold.frames++
        if (frameMs > fold.slowestMs) fold.slowestMs = frameMs
        if (frameMs > SLOW_FRAME_MS) fold.slowFrames++
    }

    /** The effect has finished. Returns the fold's line, or null when none was under way. */
    @Synchronized fun end(now: Long): String? {
        val fold = current ?: return null
        current = null
        val time = runCatching { Instant.ofEpochMilli(fold.wallMs).atZone(ZoneId.systemDefault()).format(clock) }.getOrDefault("")
        val line = foldLine(time, fold.closing, now - fold.startedAt, fold.frames, fold.slowestMs, fold.slowFrames, fold.marks, fold.setup)
        lines.addLast(line)
        while (lines.size > KEEP) lines.removeFirst()
        return line
    }

    /** A Dual-screen fold event (DualFoldLog), as a step of the fold under way. Events that are not steps are left out. */
    fun dualEvent(name: String, now: Long) {
        dualStep(name)?.let { mark(it, now) }
    }

    /** The section of a bug report. */
    @Synchronized fun report(): String = buildString {
        appendLine("Fold log (the last $KEEP folds, oldest first; +N is milliseconds after the fold began):")
        if (lines.isEmpty()) append("  (no fold since Folio started)") else append(lines.joinToString("\n") { "  $it" })
    }

    @Synchronized internal fun clearForTest() { lines.clear(); current = null }
}

/** The words a bug report uses for a Dual-screen fold event, or null for one that is not a step of the fold. */
internal fun dualStep(event: String): String? = when (event) {
    "transfer request" -> "asked for the cover"
    "transfer started" -> "cover granted"
    "transfer ended" -> "cover session ended"
    "transfer error" -> "cover error"
    "transfer end" -> "gave the cover back"
    "transfer not requested" -> "cover not asked for"
    "cover first abandoned" -> "fold given up"
    "session request" -> "asked for the preview"
    "session started" -> "preview granted"
    "first draw" -> "preview drawn"
    "session ended" -> "preview ended"
    "session error" -> "preview error"
    "session not requested" -> "preview not asked for"
    else -> null
}

/**
 * One fold as one line: when, which way, how long the effect ran, its frames, its steps in order, then the settings it ran with.
 * The numbers that say "choppy" come first, since a report's short summary cuts a long line.
 */
internal fun foldLine(time: String, closing: Boolean, totalMs: Long, frames: Int, slowestMs: Float, slowFrames: Int,
    marks: List<Pair<String, Long>>, setup: String): String = buildString {
    append(time).append(if (closing) " close" else " open")
    append(", ").append(totalMs).append(" ms, ").append(frames).append(" frames")
    if (frames > 0) append(" (slowest ").append(Math.round(slowestMs)).append(" ms, ").append(slowFrames).append(" over ")
        .append(FoldLog.SLOW_FRAME_MS.toInt()).append(" ms)")
    if (marks.isNotEmpty()) append(": ").append(marks.joinToString(", ") { "${it.first} +${it.second}" })
    if (setup.isNotEmpty()) append(" | ").append(setup)
}

/** Folio's fold settings and what the phone can do, in a few words, for a fold's line in a bug report. */
internal fun foldSetup(effectOn: Boolean, duoClip: Boolean, angleEstimated: Boolean, stayAwake: Boolean, dualOn: Boolean, testPattern: Boolean,
    canTransfer: Boolean, reduceMotion: Boolean): String = listOfNotNull(
    if (!effectOn) "effect off" else if (duoClip) "Duo Clip" else "another look",
    if (angleEstimated) "hinge in steps" else "hinge continuous",
    if (!dualOn) null else if (testPattern) "dual-screen on with the test pattern" else if (canTransfer) "dual-screen on, cover first" else "dual-screen on, preview",
    if (stayAwake) null else "stay awake off",
    if (reduceMotion) "Reduce Motion" else null,
).joinToString(", ")
