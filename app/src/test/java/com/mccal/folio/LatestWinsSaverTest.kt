package com.mccal.folio

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The background save keeps order, lets the newest snapshot win, and flush never leaves a change behind. */
class LatestWinsSaverTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val written = Collections.synchronizedList(mutableListOf<Int>())

    @After fun stop() = scope.cancel()

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!ok()) { check(System.nanoTime() < end) { "timed out: $what" }; Thread.sleep(5) }
    }

    @Test fun `rapid submits write in order and end on the newest`() {
        val saver = LatestWinsSaver<Int, Int>(scope, { it }, { written.add(it) })
        repeat(500) { saver.submit(it) }
        waitFor("newest written") { written.lastOrNull() == 499 }
        assertEquals("never out of order", written.sorted(), written.toList())
        assertEquals("no repeats", written.distinct(), written.toList())
    }

    @Test fun `flush writes the newest snapshot right away and the background path does not rewrite it older`() {
        val gate = CountDownLatch(1)
        // The first background write is held up, so snapshots 2 and 3 are waiting when flush runs.
        val started = CountDownLatch(1)
        val saver = LatestWinsSaver<Int, Int>(scope, { it }, { value ->
            if (value == 1) { started.countDown(); gate.await(5, TimeUnit.SECONDS) }
            written.add(value)
        })
        saver.submit(1)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        saver.submit(2)
        saver.submit(3)
        val flusher = Thread { saver.flush() }
        flusher.start()
        gate.countDown() // the held write finishes; flush then writes 3
        flusher.join(5000)
        waitFor("3 written") { written.contains(3) }
        Thread.sleep(50)
        assertEquals(3, written.last())
        assertTrue("older snapshots never land after newer ones", written.sorted() == written.toList())
    }

    @Test fun `flush with nothing submitted or already written does nothing`() {
        val saver = LatestWinsSaver<Int, Int>(scope, { it }, { written.add(it) })
        saver.flush()
        assertTrue(written.isEmpty())
        saver.submit(7)
        waitFor("7 written") { written == listOf(7) }
        saver.flush()
        assertEquals(listOf(7), written.toList())
    }
}
