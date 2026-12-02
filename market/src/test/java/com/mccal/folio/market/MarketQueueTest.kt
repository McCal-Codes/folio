package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketQueueTest {
    private fun change(op: MarketQueue.Op, id: String) = MarketQueue.QueuedChange(op, id, id.substringAfterLast('.'), "https://s.example/\n$id")

    @Test fun `changes stack in the order they were queued`() {
        val q = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.one")).add(change(MarketQueue.Op.REMOVE, "dev.a.two"))
            .add(change(MarketQueue.Op.UPDATE, "dev.a.three"))
        assertEquals(3, q.size)
        assertEquals(listOf("dev.a.one"), q.installs.map { it.id })
        assertEquals(listOf("dev.a.three"), q.updates.map { it.id })
        assertEquals(listOf("dev.a.two"), q.removals.map { it.id })
    }

    @Test fun `queuing a package again replaces its change in place`() {
        val q = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.one")).add(change(MarketQueue.Op.INSTALL, "dev.a.two"))
            .add(change(MarketQueue.Op.REMOVE, "dev.a.one"))
        assertEquals(listOf("dev.a.one" to MarketQueue.Op.REMOVE, "dev.a.two" to MarketQueue.Op.INSTALL), q.changes.map { it.id to it.op })
    }

    @Test fun `taking one out and clearing`() {
        val q = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.one")).add(change(MarketQueue.Op.INSTALL, "dev.a.two"))
        assertEquals(listOf("dev.a.two"), q.remove("dev.a.one").changes.map { it.id })
        assertTrue(q.clear().isEmpty())
    }

    @Test fun `past the limit nothing more is taken`() {
        var q = MarketQueue()
        repeat(MarketQueue.MAX) { q = q.add(change(MarketQueue.Op.INSTALL, "dev.a.p$it")) }
        assertSame(q, q.add(change(MarketQueue.Op.INSTALL, "dev.a.extra")))
    }

    // A fold or an unfold can rebuild the activity, and rememberSaveable keeps the queue as this text across it.
    @Test fun `the queue survives a fold as saved text, exactly`() {
        val q = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.one")).add(change(MarketQueue.Op.REMOVE, "dev.a.two"))
        assertEquals(q, MarketQueue.decode(q.encode()))
        assertEquals(MarketQueue(), MarketQueue.decode(null))
    }

    @Test fun `saved text it can't read is dropped, not guessed at`() {
        assertEquals(MarketQueue(), MarketQueue.decode("not json"))
        val partly = """[{"op":"install","id":"dev.a.one","name":"one","key":"k"},{"op":"explode","id":"dev.a.two"},{"op":"remove"}]"""
        assertEquals(listOf("dev.a.one"), MarketQueue.decode(partly).changes.map { it.id })
    }

    @Test fun `after Confirm only what was confirmed comes out, and a change made meanwhile stays`() {
        val confirmed = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.one")).add(change(MarketQueue.Op.INSTALL, "dev.a.two"))
        // While the batch ran: a new package queued, and one of the confirmed ones changed to a removal.
        val now = confirmed.add(change(MarketQueue.Op.INSTALL, "dev.a.three")).add(change(MarketQueue.Op.REMOVE, "dev.a.two"))
        val left = now.without(confirmed)
        assertEquals(listOf("dev.a.two" to MarketQueue.Op.REMOVE, "dev.a.three" to MarketQueue.Op.INSTALL), left.changes.map { it.id to it.op })
        assertTrue(confirmed.without(confirmed).isEmpty())
    }
}
