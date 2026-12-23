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

    /** The summary as lines, in the phone's language. */
    fun lines(context: Context): List<String> = listOfNotNull(
        context.getString(when (kind) {
            Kind.CRASH -> R.string.failure_what_crash
            Kind.RESTART -> R.string.failure_what_restart
            Kind.FREEZE -> R.string.failure_what_freeze
            Kind.NATIVE -> R.string.failure_what_native
            Kind.MEMORY -> R.string.failure_what_memory
            Kind.RESOURCES -> R.string.failure_what_resources
            Kind.START -> R.string.failure_what_start
            Kind.SYSTEM -> R.string.failure_what_system
            Kind.OTHER -> R.string.failure_what_other
        }),
        whenText?.let { context.getString(R.string.failure_when, it) },
        reason?.let { context.getString(R.string.failure_reason, it) },
        ranSeconds?.let { context.resources.getQuantityString(R.plurals.failure_ran, it, it) },
    )

    fun text(context: Context): String = lines(context).joinToString("\n")

    companion object {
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
            val whenText = value("Time:", "When:", "Folio last seen:")?.substringBefore(';')?.take(16)?.replace('T', ' ')
            val reason = when (kind) {
                // The error's class only: its message can hold anything, and the full report is the place for that.
                Kind.CRASH -> lines.dropWhile { it.isNotBlank() }.firstOrNull { it.isNotBlank() }?.substringBefore(':')?.trim()?.take(120)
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
