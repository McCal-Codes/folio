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
    private const val STACK_FRAMES = 24
    private const val MAX_WRITE = 1000

    private var writes: androidx.compose.runtime.snapshots.ObserverHandle? = null

    fun on() {
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = androidx.tracing.Trace.isEnabled()
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = androidx.tracing.Trace.beginSection(info.take(MAX_SECTION))
            override fun traceEventEnd() = androidx.tracing.Trace.endSection()
        })
        // Each state write outside a composition gets a section holding its call stack, so a trace shows what set off a
        // recomposition, not only what was rebuilt.
        if (writes == null) writes = androidx.compose.runtime.snapshots.Snapshot.registerGlobalWriteObserver { _ ->
            if (androidx.tracing.Trace.isEnabled()) {
                // The fast build shrinks names, so the stack is written whole (its first frames) for retrace to read back.
                val stack = Throwable().stackTrace.drop(1).take(STACK_FRAMES).joinToString(" < ") { "${it.className}.${it.methodName}:${it.lineNumber}" }
                androidx.tracing.Trace.beginSection("write $stack".take(MAX_WRITE)) // english-only
                androidx.tracing.Trace.endSection()
            }
        }
    }
}
