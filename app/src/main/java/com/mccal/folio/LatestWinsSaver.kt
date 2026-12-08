package com.mccal.folio

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * Saves a snapshot without making the caller wait. Home used to turn its whole state into JSON and write it on the
 * main thread after every drop, which showed up as a hitch right when the icon lands. Now the caller hands over an
 * immutable snapshot ([submit], cheap), a background coroutine encodes it, and a second hop does the disk write.
 *
 * Writes can never land out of order: every snapshot gets a number, the last one wins (a newer snapshot replaces one
 * nobody has started on yet), and the write itself only runs if nothing newer was already written. [flush] is the
 * synchronous way out for the moments that must not lose a change (Home leaving the screen, the model being cleared):
 * it writes the newest snapshot on the calling thread, if the background path hasn't already.
 */
internal class LatestWinsSaver<S : Any, E : Any>(
    scope: CoroutineScope,
    private val encode: (S) -> E,
    private val write: (E) -> Unit,
    encodeContext: CoroutineContext = Dispatchers.Default,
    private val writeContext: CoroutineContext = Dispatchers.IO,
) {
    private class Numbered<S>(val number: Long, val snapshot: S)

    private val counter = AtomicLong()
    @Volatile private var newest: Numbered<S>? = null
    private val lock = Any()
    private var written = 0L // guarded by lock
    // Conflated: while the worker is busy, only the latest wake-up is kept, which is the coalescing.
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch(encodeContext) {
            for (ignored in wakeups) {
                val item = newest ?: continue
                val encoded = encode(item.snapshot)
                withContext(writeContext) { writeIfNewer(item.number, encoded) }
            }
        }
    }

    /** Queues [snapshot] to be saved soon. Snapshots must not change after this call. */
    fun submit(snapshot: S) {
        newest = Numbered(counter.incrementAndGet(), snapshot)
        wakeups.trySend(Unit)
    }

    /** Writes the newest snapshot now, on this thread, unless it is already written. */
    fun flush() {
        val item = newest ?: return
        synchronized(lock) {
            if (item.number <= written) return
            write(encode(item.snapshot))
            written = item.number
        }
    }

    private fun writeIfNewer(number: Long, encoded: E) = synchronized(lock) {
        if (number <= written) return@synchronized
        write(encoded)
        written = number
    }
}
