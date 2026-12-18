package com.mccal.folio

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi

/**
 * Folio Dev only: names each composable that recomposes in the system trace, so a trace taken with `atrace view` shows which parts of
 * the screen are being rebuilt (Compose itself only writes "Compose:recompose"). Off until the COMPOSE_TRACE command turns it on, and it
 * costs nothing while no trace is running. See docs/dev-mode.md.
 */
@OptIn(InternalComposeTracingApi::class)
internal object ComposeTrace {
    private const val MAX_SECTION = 120

    fun on() = Composer.setTracer(object : CompositionTracer {
        override fun isTraceInProgress() = androidx.tracing.Trace.isEnabled()
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = androidx.tracing.Trace.beginSection(info.take(MAX_SECTION))
        override fun traceEventEnd() = androidx.tracing.Trace.endSection()
    })
}
