package com.mccal.folio

import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import java.io.File

/**
 * A short plain summary of one saved failure: what stopped, when, the reason and how long Folio had run. It is shown in
 * full before it can be shared, and the shared text is exactly that text: no stack, trail, logs or screenshots.
 * [what] is one of the [Kind] values; [whenText], [reason] and [ranSeconds] are null when the report did not record them.
 */
internal data class FailureSummary(val kind: Kind, val whenText: String?, val reason: String?, val ranSeconds: Int?) {
    enum class Kind { CRASH, RESTART, FREEZE, NATIVE, MEMORY, RESOURCES, START, SYSTEM, OTHER }

    /** What stopped, as one sentence in the phone's language. */
    fun what(context: Context): String = context.getString(when (kind) {
            Kind.CRASH -> R.string.failure_what_crash
            Kind.RESTART -> R.string.failure_what_restart
            Kind.FREEZE -> R.string.failure_what_freeze
            Kind.NATIVE -> R.string.failure_what_native
            Kind.MEMORY -> R.string.failure_what_memory
            Kind.RESOURCES -> R.string.failure_what_resources
            Kind.START -> R.string.failure_what_start
            Kind.SYSTEM -> R.string.failure_what_system
            Kind.OTHER -> R.string.failure_what_other
        })

    /** The summary as lines, in the phone's language. */
    fun lines(context: Context): List<String> = listOfNotNull(
        what(context),
        whenText?.let { context.getString(R.string.failure_when, localTime(context, it)) },
        reason?.let { context.getString(R.string.failure_reason, if (kind == Kind.CRASH) shortErrorName(it) else it) },
        ranSeconds?.let { context.resources.getQuantityString(R.plurals.failure_ran, it, it) },
    )

    /** [iso] (`2026-12-20T08:15`) in the phone's own date and time style; as written when it cannot be read. */
    private fun localTime(context: Context, iso: String): String = runCatching {
        java.time.LocalDateTime.parse(iso).format(java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)
            .withLocale(context.resources.configuration.locales[0]))
    }.getOrDefault(iso)

    fun text(context: Context): String = lines(context).joinToString("\n")

    companion object {
        /** An older report has no Error line: its stack starts with the error's class, which ends in Exception or Error. */
        private val OLD_ERROR = Regex("^[\\w.$]+(Exception|Error)\\b")

        private val EXITS = mapOf(
            ApplicationExitInfo.REASON_ANR to Kind.FREEZE, ApplicationExitInfo.REASON_CRASH_NATIVE to Kind.NATIVE,
            ApplicationExitInfo.REASON_LOW_MEMORY to Kind.MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE to Kind.RESOURCES,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE to Kind.START, ApplicationExitInfo.REASON_SIGNALED to Kind.SYSTEM)

        /** Reads the summary out of a saved report's text (see [CrashLog.report] and [Diagnostics]). Only the first lines and the stack's first line are read. */
        fun parse(report: String): FailureSummary {
            val lines = report.lines()
            fun value(vararg prefixes: String) = lines.firstNotNullOfOrNull { line -> prefixes.firstOrNull { line.startsWith(it) }?.let { line.removePrefix(it).trim() } }
            val first = lines.firstOrNull().orEmpty()
            val kind = when {
                first == "Folio crash report" -> Kind.CRASH
                first.startsWith("Phone restarted") -> Kind.RESTART
                else -> EXITS.entries.firstOrNull { first == "Folio ${Diagnostics.label(it.key)}" }?.value ?: Kind.OTHER
            }
            val whenText = value("Time:", "When:", "Folio last seen:")?.substringBefore(';')?.take(16)
            val reason = when (kind) {
                // The error's class only: its message can hold anything, and the full report is the place for that.
                Kind.CRASH -> (value("Error:") ?: lines.firstOrNull { OLD_ERROR.containsMatchIn(it) }?.substringBefore(':'))?.trim()?.take(120)
                Kind.RESTART -> null
                else -> value("Reason:")?.substringBefore(" (status")?.take(120)
            }?.takeIf { it.isNotEmpty() }
            val ran = value("Ran:")?.removeSuffix("s")?.trim()?.toIntOrNull()
            return FailureSummary(kind, whenText, reason, ran)
        }

        fun of(file: File): FailureSummary = parse(runCatching { file.readText().take(60_000) }.getOrDefault(""))
    }
}

/** Share sheet with only the summary text, so what the user read is all that leaves. */
internal fun failureSummaryShareIntent(text: String): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Folio failure summary").putExtra(Intent.EXTRA_TEXT, text), "Share failure summary") // english-only

/** Failures of one kind and reason, counted. [latest] is the newest of them. */
internal data class FailureGroup(val kind: FailureSummary.Kind, val reason: String?, val count: Int, val latest: String?)

/** [summaries] (newest first) grouped by kind and reason, counted; the group of the newest failure comes first. */
internal fun failureGroups(summaries: List<FailureSummary>): List<FailureGroup> =
    summaries.groupBy { it.kind to it.reason }.map { (key, same) -> FailureGroup(key.first, key.second, same.size, same.first().whenText) }

/**
 * An error class as people read it: `android.app.RemoteServiceException$CrashedByAdbException` shows as `CrashedByAdbException`.
 * The package and any outer class go; a numbered inner class (`Foo$1`) keeps its outer name. The full name stays in the report.
 */
internal fun shortErrorName(name: String): String {
    val simple = name.substringAfterLast('.')
    val inner = simple.substringAfterLast('$')
    return if (inner.isEmpty() || inner.all { it.isDigit() }) simple.substringBefore('$') else inner
}
